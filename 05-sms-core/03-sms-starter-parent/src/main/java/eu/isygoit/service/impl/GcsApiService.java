package eu.isygoit.service.impl;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Bucket;
import com.google.cloud.storage.BucketInfo;
import com.google.cloud.storage.HttpMethod;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import com.google.api.gax.paging.Page;
import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlMethod;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.config.SmsStorageProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Native Google Cloud Storage operations used by the SMS adapter.
 */
@Service
public class GcsApiService {

    private static final String CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform";
    private static final String TAG_METADATA_PREFIX = "sms-tag-";
    private final ConcurrentMap<String, Storage> clientsByTenant = new ConcurrentHashMap<>();
    private final SmsStorageProperties storageProperties;

    public GcsApiService(SmsStorageProperties storageProperties) {
        this.storageProperties = storageProperties;
    }

    public Storage getConnection(StorageConfig config) {
        validateConfig(config);
        return clientsByTenant.computeIfAbsent(config.getTenant(), tenant -> createClient(config));
    }

    public void updateConnection(StorageConfig config) {
        validateConfig(config);
        Storage replacement = createClient(config);
        Storage previous = clientsByTenant.put(config.getTenant(), replacement);
        closeClient(previous);
    }

    public void removeConnection(String tenant) {
        if (!StringUtils.hasText(tenant)) {
            throw new IllegalArgumentException("GCS tenant cannot be empty");
        }
        closeClient(clientsByTenant.remove(tenant));
    }

    public void upload(StorageConfig config, String bucketName, String objectName,
                       MultipartFile multipartFile, Map<String, String> tags) throws IOException {
        validateObjectParams(bucketName, objectName);
        if (multipartFile == null || multipartFile.isEmpty()) {
            throw new IllegalArgumentException("Multipart file cannot be null or empty");
        }

        Storage storage = getConnection(config);
        ensureBucket(storage, bucketName, configuredRegion(config));
        BlobInfo blobInfo = BlobInfo.newBuilder(BlobId.of(bucketName, objectName))
                .setContentType(StringUtils.hasText(multipartFile.getContentType())
                        ? multipartFile.getContentType() : "application/octet-stream")
                .setMetadata(toTagMetadata(tags))
                .build();
        try (java.io.InputStream inputStream = multipartFile.getInputStream()) {
            storage.create(blobInfo, inputStream);
        }
    }

    public byte[] download(StorageConfig config, String bucketName, String objectName, String versionId) {
        Blob blob = requireBlob(getConnection(config), bucketName, objectName, versionId);
        return blob.getContent();
    }

    public InputStream downloadStream(StorageConfig config, String bucketName, String objectName, String versionId) {
        Blob blob = requireBlob(getConnection(config), bucketName, objectName, versionId);
        return Channels.newInputStream(blob.reader());
    }

    public void deleteFile(StorageConfig config, String bucketName, String objectName) {
        validateObjectParams(bucketName, objectName);
        getConnection(config).delete(BlobId.of(bucketName, objectName));
    }

    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        validateBucketName(bucketName);
        Storage storage = getConnection(config);
        List<Blob> blobs = stream(storage.list(bucketName, Storage.BlobListOption.versions(true)).iterateAll())
                .collect(Collectors.toList());
        Map<String, Long> latestGenerationByName = new HashMap<>();
        for (Blob blob : blobs) {
            latestGenerationByName.merge(blob.getName(), generation(blob), Math::max);
        }
        return blobs.stream()
                .map(blob -> toDto(blob, latestGenerationByName.get(blob.getName())))
                .collect(Collectors.toList());
    }

    public eu.isygoit.dto.data.ObjectStoragePageDto getObjectsPage(
            StorageConfig config, String bucketName, int pageSize, String cursor) {
        validatePageSize(pageSize);
        Storage storage = getConnection(config);
        List<Storage.BlobListOption> options = new ArrayList<>();
        options.add(Storage.BlobListOption.pageSize((long) pageSize));
        if (StringUtils.hasText(cursor)) {
            options.add(Storage.BlobListOption.pageToken(cursor));
        }
        Page<Blob> page = storage.list(bucketName, options.toArray(new Storage.BlobListOption[0]));
        List<FileStorageDto> content = stream(page.getValues())
                .map(blob -> toDto(blob, generation(blob)))
                .collect(Collectors.toList());
        String nextCursor = page.getNextPageToken();
        return eu.isygoit.dto.data.ObjectStoragePageDto.builder()
                .content(content)
                .nextCursor(nextCursor)
                .hasMore(StringUtils.hasText(nextCursor))
                .build();
    }

    private void validatePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > 500) {
            throw new IllegalArgumentException("Page size must be between 1 and 500");
        }
    }

    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName,
                                                Map<String, String> tags,
                                                IEnumLogicalOperator.Types condition) {
        Map<String, String> requestedTags = normalizeTags(tags);
        if (requestedTags.isEmpty()) {
            throw new IllegalArgumentException("Tags cannot be null or empty");
        }
        if (condition == null) {
            throw new IllegalArgumentException("Tag matching condition cannot be null");
        }

        List<FileStorageDto> matches = new ArrayList<>();
        for (FileStorageDto object : getObjects(config, bucketName)) {
            Map<String, String> objectTags = extractTags(object.metadata);
            boolean accepted = condition == IEnumLogicalOperator.Types.AND
                    ? requestedTags.entrySet().stream().allMatch(entry ->
                    entry.getValue().equals(objectTags.get(entry.getKey())))
                    : requestedTags.entrySet().stream().anyMatch(entry ->
                    entry.getValue().equals(objectTags.get(entry.getKey())));
            if (accepted) {
                object.tags = requestedTags.entrySet().stream()
                        .filter(entry -> entry.getValue().equals(objectTags.get(entry.getKey())))
                        .map(Map.Entry::getValue)
                        .distinct()
                        .collect(Collectors.toList());
                matches.add(object);
            }
        }
        return matches;
    }

    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        validateObjectParams(bucketName, objectName);
        if (tags == null) {
            throw new IllegalArgumentException("Tags cannot be null");
        }
        Storage storage = getConnection(config);
        Blob blob = storage.get(BlobId.of(bucketName, objectName));
        if (blob == null) {
            throw new IllegalArgumentException("GCS object does not exist: " + objectName);
        }

        Map<String, String> metadata = blob.getMetadata() == null
                ? new HashMap<>() : new HashMap<>(blob.getMetadata());
        metadata.keySet().removeIf(key -> key.toLowerCase(Locale.ROOT).startsWith(TAG_METADATA_PREFIX));
        metadata.putAll(toTagMetadata(tags));
        storage.update(BlobInfo.newBuilder(blob.getBlobId()).setMetadata(metadata).build());
    }

    public void deleteObjects(StorageConfig config, String bucketName, List<ObjectDeleteRequestDto> objects) {
        validateBucketName(bucketName);
        if (objects == null || objects.isEmpty()) {
            throw new IllegalArgumentException("Objects list cannot be null or empty");
        }

        Storage storage = getConnection(config);
        List<String> failures = new ArrayList<>();
        for (ObjectDeleteRequestDto object : objects) {
            if (object == null || !StringUtils.hasText(object.getObjectName())) {
                failures.add("Object name cannot be empty");
                continue;
            }
            try {
                BlobId blobId = StringUtils.hasText(object.getVersionId())
                        ? BlobId.of(bucketName, object.getObjectName(), parseGeneration(object.getVersionId()))
                        : BlobId.of(bucketName, object.getObjectName());
                storage.delete(blobId);
            } catch (RuntimeException e) {
                failures.add(object.getObjectName() + ": " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("GCS object deletion was partially unsuccessful: "
                    + String.join("; ", failures));
        }
    }

    public void makeBucket(StorageConfig config, String bucketName) {
        validateBucketName(bucketName);
        ensureBucket(getConnection(config), bucketName, configuredRegion(config));
    }

    public void setVersioningBucket(StorageConfig config, String bucketName, boolean enabled) {
        validateBucketName(bucketName);
        Storage storage = getConnection(config);
        Bucket bucket = storage.get(bucketName);
        if (bucket == null) {
            throw new IllegalArgumentException("GCS bucket does not exist: " + bucketName);
        }
        storage.update(BucketInfo.newBuilder(bucketName).setVersioningEnabled(enabled).build());
    }

    public void deleteBucket(StorageConfig config, String bucketName) {
        validateBucketName(bucketName);
        getConnection(config).delete(bucketName);
    }

    public List<BucketDto> getBuckets(StorageConfig config) {
        return stream(getConnection(config).list().iterateAll())
                .map(bucket -> BucketDto.builder()
                        .name(bucket.getName())
                        .creationDate(bucket.getCreateTime() == null ? null
                                : LocalDateTime.ofInstant(Instant.ofEpochMilli(bucket.getCreateTime()),
                                ZoneId.systemDefault()))
                        .bucketRegion(bucket.getLocation())
                        .build())
                .collect(Collectors.toList());
    }

    public StorageObjectMetadataDto getMetaData(StorageConfig config, String bucketName, String objectName, String versionId) {
        Storage storage = getConnection(config);
        Blob blob = requireBlob(storage, bucketName, objectName, versionId);
        Blob current = storage.get(BlobId.of(bucketName, objectName));
        Map<String, String> allMetadata = blob.getMetadata() == null
                ? Collections.emptyMap() : blob.getMetadata();
        return StorageObjectMetadataDto.builder()
                .bucketName(bucketName)
                .objectName(objectName)
                .size(blob.getSize() == null ? 0L : blob.getSize())
                .contentType(blob.getContentType())
                .etag(blob.getEtag())
                .versionID(String.valueOf(generation(blob)))
                .currentVersion(current != null && generation(current) == generation(blob))
                .lastModified(blob.getUpdateTime() == null ? null
                        : Instant.ofEpochMilli(blob.getUpdateTime()).toString())
                .tags(extractTags(allMetadata))
                .metadata(allMetadata)
                .build();
    }

    public String getPresignedUrl(StorageConfig config, String bucketName, String objectName) {
        validateObjectParams(bucketName, objectName);
        Storage storage = getConnection(config);
        Blob blob = storage.get(BlobId.of(bucketName, objectName));
        if (blob == null) {
            throw new IllegalArgumentException("GCS object does not exist: " + objectName);
        }
        return storage.signUrl(blob, storageProperties.getDefaultExpirationSeconds(), TimeUnit.SECONDS,
                Storage.SignUrlOption.withV4Signature()).toString();
    }

    public PresignedUrlDto getPresignedUrl(StorageConfig config, String bucketName, String objectName,
                                           PresignedUrlRequestDto options) {
        validateObjectParams(bucketName, objectName);
        if (options == null) {
            throw new IllegalArgumentException("Presigned URL options cannot be null");
        }
        long expirationSeconds = options.validateAndGetExpirationSeconds(
                storageProperties.getDefaultExpirationSeconds(), storageProperties.getMaximumExpirationSeconds());
        Storage storage = getConnection(config);
        BlobInfo.Builder blobInfoBuilder = BlobInfo.newBuilder(BlobId.of(bucketName, objectName));
        if (options.getMethod() == PresignedUrlMethod.PUT
                && StringUtils.hasText(options.getContentType())) {
            blobInfoBuilder.setContentType(options.getContentType());
        }

        List<Storage.SignUrlOption> signOptions = new ArrayList<>();
        signOptions.add(Storage.SignUrlOption.withV4Signature());
        signOptions.add(Storage.SignUrlOption.httpMethod(HttpMethod.valueOf(options.getMethod().name())));
        if (StringUtils.hasText(options.getContentType())) {
            signOptions.add(Storage.SignUrlOption.withContentType());
        }

        Map<String, String> queryParams = new LinkedHashMap<>();
        if (StringUtils.hasText(options.getVersionId())) {
            queryParams.put("generation", String.valueOf(parseGeneration(options.getVersionId())));
        }
        if (StringUtils.hasText(options.getResponseContentType())) {
            queryParams.put("response-content-type", options.getResponseContentType());
        }
        if (StringUtils.hasText(options.getResponseContentDisposition())) {
            queryParams.put("response-content-disposition", options.getResponseContentDisposition());
        }
        if (!queryParams.isEmpty()) {
            signOptions.add(Storage.SignUrlOption.withQueryParams(queryParams));
        }

        String signedUrl = storage.signUrl(blobInfoBuilder.build(), expirationSeconds, TimeUnit.SECONDS,
                signOptions.toArray(new Storage.SignUrlOption[0])).toString();
        Map<String, String> requiredHeaders = StringUtils.hasText(options.getContentType())
                ? Collections.singletonMap("Content-Type", options.getContentType())
                : Collections.emptyMap();
        return PresignedUrlDto.builder()
                .url(signedUrl)
                .method(options.getMethod())
                .expiresAt(Instant.now().plusSeconds(expirationSeconds))
                .requiredHeaders(requiredHeaders)
                .build();
    }

    @PreDestroy
    public void close() {
        RuntimeException closeFailure = null;
        for (Storage storage : clientsByTenant.values()) {
            try {
                closeClient(storage);
            } catch (RuntimeException e) {
                if (closeFailure == null) {
                    closeFailure = e;
                } else {
                    closeFailure.addSuppressed(e);
                }
            }
        }
        clientsByTenant.clear();
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    private Storage createClient(StorageConfig config) {
        try (InputStream credentialsJson =
                     new ByteArrayInputStream(config.getPassword().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            GoogleCredentials credentials = ServiceAccountCredentials.fromStream(credentialsJson)
                    .createScoped(Collections.singleton(CLOUD_PLATFORM_SCOPE));
            String endpoint = StringUtils.hasText(config.getUrl())
                    ? config.getUrl() : storageProperties.getProviders().getGcs().getEndpoint();
            return StorageOptions.newBuilder()
                    .setProjectId(config.getUserName())
                    .setCredentials(credentials)
                    .setHost(endpoint.replaceAll("/+$", ""))
                    .build()
                    .getService();
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("Unable to initialize GCS credentials or client for tenant "
                    + config.getTenant(), e);
        }
    }

    private void ensureBucket(Storage storage, String bucketName, String region) {
        if (storage.get(bucketName) == null) {
            String location = StringUtils.hasText(region) ? region : "US";
            storage.create(BucketInfo.newBuilder(bucketName).setLocation(location).build());
        }
    }

    private Blob requireBlob(Storage storage, String bucketName, String objectName, String versionId) {
        validateObjectParams(bucketName, objectName);
        BlobId blobId = StringUtils.hasText(versionId)
                ? BlobId.of(bucketName, objectName, parseGeneration(versionId))
                : BlobId.of(bucketName, objectName);
        Blob blob = storage.get(blobId);
        if (blob == null) {
            throw new IllegalArgumentException("GCS object does not exist: " + objectName);
        }
        return blob;
    }

    private FileStorageDto toDto(Blob blob, long latestGeneration) {
        FileStorageDto dto = new FileStorageDto();
        dto.objectName = blob.getName();
        dto.size = blob.getSize() == null ? 0L : blob.getSize();
        dto.etag = blob.getEtag();
        dto.versionID = String.valueOf(generation(blob));
        dto.currentVersion = generation(blob) == latestGeneration;
        if (blob.getUpdateTime() != null) {
            dto.lastModified = Instant.ofEpochMilli(blob.getUpdateTime()).atZone(ZoneId.systemDefault());
        }
        dto.metadata = blob.getMetadata() == null
                ? Collections.emptyMap() : new LinkedHashMap<>(blob.getMetadata());
        dto.tags = new ArrayList<>(extractTags(dto.metadata).values());
        return dto;
    }

    private Map<String, String> toTagMetadata(Map<String, String> tags) {
        Map<String, String> normalized = tags == null ? Collections.emptyMap() : normalizeTags(tags);
        Map<String, String> metadata = new LinkedHashMap<>();
        normalized.forEach((key, value) -> metadata.put(TAG_METADATA_PREFIX + key, value));
        return metadata;
    }

    private Map<String, String> normalizeTags(Map<String, String> tags) {
        if (tags == null) {
            throw new IllegalArgumentException("Tags cannot be null");
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        tags.forEach((key, value) -> {
            if (!StringUtils.hasText(key) || value == null) {
                throw new IllegalArgumentException("Tag keys must be non-empty and values cannot be null");
            }
            String normalizedKey = key.toLowerCase(Locale.ROOT);
            if (!normalizedKey.matches("[a-z0-9_-]+")) {
                throw new IllegalArgumentException("GCS tag keys may only contain letters, digits, '_' and '-': " + key);
            }
            if (normalized.putIfAbsent(normalizedKey, value) != null) {
                throw new IllegalArgumentException("Duplicate GCS tag key after normalization: " + key);
            }
        });
        return normalized;
    }

    private Map<String, String> extractTags(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> tags = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            String normalizedKey = key.toLowerCase(Locale.ROOT);
            if (normalizedKey.startsWith(TAG_METADATA_PREFIX)) {
                tags.put(normalizedKey.substring(TAG_METADATA_PREFIX.length()), value);
            }
        });
        return tags;
    }

    private long generation(Blob blob) {
        return blob.getGeneration() == null ? 0L : blob.getGeneration();
    }

    private <T> Stream<T> stream(Iterable<T> values) {
        return StreamSupport.stream(values.spliterator(), false);
    }

    private long parseGeneration(String versionId) {
        try {
            return Long.parseLong(versionId);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("GCS version ID must be a numeric object generation", e);
        }
    }

    private void validateConfig(StorageConfig config) {
        if (config == null || !StringUtils.hasText(config.getTenant())
                || !StringUtils.hasText(config.getUserName())
                || !StringUtils.hasText(config.getPassword())
                || (!StringUtils.hasText(config.getUrl())
                && !StringUtils.hasText(storageProperties.getProviders().getGcs().getEndpoint()))) {
            throw new IllegalArgumentException(
                    "GCS configuration requires tenant, project ID, service account JSON and endpoint URL");
        }
    }

    private String configuredRegion(StorageConfig config) {
        return StringUtils.hasText(config.getRegion())
                ? config.getRegion() : storageProperties.getProviders().getGcs().getDefaultRegion();
    }

    private void validateBucketName(String bucketName) {
        if (!StringUtils.hasText(bucketName)) {
            throw new IllegalArgumentException("Bucket name cannot be empty");
        }
    }

    private void validateObjectParams(String bucketName, String objectName) {
        validateBucketName(bucketName);
        if (!StringUtils.hasText(objectName)) {
            throw new IllegalArgumentException("Object name cannot be empty");
        }
    }

    private void closeClient(Storage storage) {
        if (storage != null) {
            try {
                storage.close();
            } catch (Exception e) {
                throw new IllegalStateException("Failed to close GCS client", e);
            }
        }
    }
}

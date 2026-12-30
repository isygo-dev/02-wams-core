package eu.isygoit.service.impl;

import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.azure.storage.blob.BlobServiceVersion;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobItem;
import com.azure.storage.blob.models.BlobListDetails;
import com.azure.storage.blob.models.BlobProperties;
import com.azure.storage.blob.models.ListBlobsOptions;
import com.azure.core.http.rest.PagedResponse;
import com.azure.storage.blob.sas.BlobSasPermission;
import com.azure.storage.blob.sas.BlobServiceSasSignatureValues;
import com.azure.storage.common.StorageSharedKeyCredential;
import com.azure.storage.common.sas.SasProtocol;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlMethod;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.enums.IEnumStorage;
import eu.isygoit.model.StorageConfig;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Native Azure Blob operations shared by Azure Blob Storage and Azure Stack Hub.
 */
@Service
public class AzureBlobApiService {

    private final ConcurrentMap<String, BlobServiceClient> clientsByTenant = new ConcurrentHashMap<>();
    private final SmsStorageProperties storageProperties;

    public AzureBlobApiService(SmsStorageProperties storageProperties) {
        this.storageProperties = storageProperties;
    }

    public BlobServiceClient getConnection(StorageConfig config) {
        validateConfig(config);
        return clientsByTenant.computeIfAbsent(config.getTenant(), tenant -> createClient(config));
    }

    public void updateConnection(StorageConfig config) {
        validateConfig(config);
        clientsByTenant.put(config.getTenant(), createClient(config));
    }

    public void removeConnection(String tenant) {
        if (!StringUtils.hasText(tenant)) {
            throw new IllegalArgumentException("Azure storage tenant cannot be empty");
        }
        clientsByTenant.remove(tenant);
    }

    public void upload(StorageConfig config, String containerName, String objectName,
                       MultipartFile multipartFile, Map<String, String> tags) throws IOException {
        validateObjectParams(containerName, objectName);
        if (multipartFile == null || multipartFile.isEmpty()) {
            throw new IllegalArgumentException("Multipart file cannot be null or empty");
        }

        BlobContainerClient container = getConnection(config).getBlobContainerClient(containerName);
        container.createIfNotExists();
        BlobClient blob = container.getBlobClient(objectName);
        String contentType = StringUtils.hasText(multipartFile.getContentType())
                ? multipartFile.getContentType() : "application/octet-stream";
        try (java.io.InputStream inputStream = multipartFile.getInputStream()) {
            blob.getBlockBlobClient().upload(inputStream, multipartFile.getSize(), true);
        }
        blob.setHttpHeaders(new BlobHttpHeaders().setContentType(contentType));
        if (tags != null && !tags.isEmpty()) {
            blob.setTags(validateTags(tags));
        }
    }

    public byte[] download(StorageConfig config, String containerName, String objectName, String versionId) {
        BlobClient blob = getBlobClient(config, containerName, objectName, versionId);
        return blob.downloadContent().toBytes();
    }

    public InputStream downloadStream(StorageConfig config, String containerName, String objectName, String versionId) {
        return getBlobClient(config, containerName, objectName, versionId).openInputStream();
    }

    public void deleteFile(StorageConfig config, String containerName, String objectName) {
        validateObjectParams(containerName, objectName);
        getConnection(config).getBlobContainerClient(containerName).getBlobClient(objectName).deleteIfExists();
    }

    public List<FileStorageDto> getObjects(StorageConfig config, String containerName) {
        validateContainerName(containerName);
        BlobContainerClient container = getConnection(config).getBlobContainerClient(containerName);
        BlobListDetails details = new BlobListDetails().setRetrieveMetadata(true)
                .setRetrieveTags(true).setRetrieveVersions(true);
        ListBlobsOptions options = new ListBlobsOptions().setDetails(details);
        return StreamSupport.stream(container.listBlobs(options, null).spliterator(), false)
                .filter(item -> !item.isDeleted() && !Boolean.TRUE.equals(item.isPrefix()))
                .map(this::toFileDto)
                .collect(Collectors.toList());
    }

    public eu.isygoit.dto.data.ObjectStoragePageDto getObjectsPage(
            StorageConfig config, String containerName, int pageSize, String cursor) {
        validatePageSize(pageSize);
        validateContainerName(containerName);
        BlobContainerClient container = getConnection(config).getBlobContainerClient(containerName);
        BlobListDetails details = new BlobListDetails().setRetrieveMetadata(true).setRetrieveTags(true);
        ListBlobsOptions options = new ListBlobsOptions().setDetails(details);
        PagedResponse<BlobItem> page = container.listBlobs(options, null)
                .iterableByPage(cursor, pageSize)
                .iterator()
                .next();
        List<FileStorageDto> content = page.getValue().stream()
                .filter(item -> !item.isDeleted() && !Boolean.TRUE.equals(item.isPrefix()))
                .map(this::toFileDto)
                .collect(Collectors.toList());
        String nextCursor = page.getContinuationToken();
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

    public List<FileStorageDto> getObjectByTags(StorageConfig config, String containerName,
                                                 Map<String, String> tags,
                                                 IEnumLogicalOperator.Types condition) {
        List<FileStorageDto> objects = getObjects(config, containerName);
        if (tags == null || tags.isEmpty()) {
            return objects;
        }
        return objects.stream().filter(object -> matches(object.tags, tags, condition))
                .collect(Collectors.toList());
    }

    public void updateTags(StorageConfig config, String containerName, String objectName, Map<String, String> tags) {
        validateObjectParams(containerName, objectName);
        if (tags == null) {
            throw new IllegalArgumentException("Tags cannot be null");
        }
        getConnection(config).getBlobContainerClient(containerName)
                .getBlobClient(objectName).setTags(validateTags(tags));
    }

    public void deleteObjects(StorageConfig config, String containerName, List<ObjectDeleteRequestDto> objects) {
        validateContainerName(containerName);
        if (objects == null) {
            throw new IllegalArgumentException("Object deletion list cannot be null");
        }
        BlobContainerClient container = getConnection(config).getBlobContainerClient(containerName);
        List<String> failures = new ArrayList<>();
        for (ObjectDeleteRequestDto object : objects) {
            if (object == null || !StringUtils.hasText(object.getObjectName())) {
                failures.add("An object name is empty");
                continue;
            }
            try {
                BlobClient blob = container.getBlobClient(object.getObjectName());
                if (StringUtils.hasText(object.getVersionId())) {
                    blob.getVersionClient(object.getVersionId()).deleteIfExists();
                } else {
                    blob.deleteIfExists();
                }
            } catch (RuntimeException e) {
                failures.add(object.getObjectName() + ": " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("Azure bulk deletion was partially unsuccessful: "
                    + String.join("; ", failures));
        }
    }

    public void makeBucket(StorageConfig config, String containerName) {
        validateContainerName(containerName);
        getConnection(config).getBlobContainerClient(containerName).createIfNotExists();
    }

    public void deleteBucket(StorageConfig config, String containerName) {
        validateContainerName(containerName);
        getConnection(config).deleteBlobContainerIfExists(containerName);
    }

    public List<BucketDto> getBuckets(StorageConfig config) {
        return StreamSupport.stream(getConnection(config).listBlobContainers().spliterator(), false)
                .map(container -> {
                    BucketDto dto = new BucketDto();
                    dto.setName(container.getName());
                    if (container.getProperties() != null && container.getProperties().getLastModified() != null) {
                        dto.setCreationDate(LocalDateTime.ofInstant(
                                container.getProperties().getLastModified().toInstant(), ZoneId.systemDefault()));
                    }
                    return dto;
                })
                .collect(Collectors.toList());
    }

    public void setVersioningBucket(StorageConfig config, String containerName, boolean enabled) {
        validateContainerName(containerName);
        throw new UnsupportedOperationException(
                "Azure Blob versioning is configured at the storage account level, not per container");
    }

    public StorageObjectMetadataDto getMetaData(StorageConfig config, String containerName, String objectName, String versionId) {
        BlobClient blob = getBlobClient(config, containerName, objectName, versionId);
        BlobProperties properties = blob.getProperties();
        Map<String, String> tags = blob.getTags();
        return StorageObjectMetadataDto.builder()
                .objectName(objectName)
                .bucketName(containerName)
                .size(properties.getBlobSize())
                .contentType(properties.getContentType())
                .etag(properties.getETag())
                .versionID(properties.getVersionId())
                .currentVersion(Boolean.TRUE.equals(properties.isCurrentVersion()))
                .tags(tags == null ? Collections.emptyMap() : new LinkedHashMap<>(tags))
                .metadata(properties.getMetadata() == null
                        ? Collections.emptyMap() : new LinkedHashMap<>(properties.getMetadata()))
                .lastModified(properties.getLastModified() == null ? null : properties.getLastModified().toString())
                .build();
    }

    public String getPresignedUrl(StorageConfig config, String containerName, String objectName) {
        PresignedUrlRequestDto options = new PresignedUrlRequestDto();
        return getPresignedUrl(config, containerName, objectName, options).getUrl();
    }

    public PresignedUrlDto getPresignedUrl(StorageConfig config, String containerName, String objectName,
                                           PresignedUrlRequestDto options) {
        validateObjectParams(containerName, objectName);
        if (options == null) {
            throw new IllegalArgumentException("Presigned URL options cannot be null");
        }
        long expirationSeconds = options.validateAndGetExpirationSeconds(
                storageProperties.getDefaultExpirationSeconds(), storageProperties.getMaximumExpirationSeconds());
        BlobClient blob = getBlobClient(config, containerName, objectName, options.getVersionId());
        BlobSasPermission permissions = new BlobSasPermission();
        Map<String, String> requiredHeaders = Collections.emptyMap();
        if (options.getMethod() == PresignedUrlMethod.PUT) {
            permissions.setCreatePermission(true).setWritePermission(true);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("x-ms-blob-type", "BlockBlob");
            if (StringUtils.hasText(options.getContentType())) {
                headers.put("Content-Type", options.getContentType());
            }
            requiredHeaders = headers;
        } else if (options.getMethod() == PresignedUrlMethod.DELETE) {
            permissions.setDeletePermission(true);
            if (StringUtils.hasText(options.getVersionId())) {
                permissions.setDeleteVersionPermission(true);
            }
        } else {
            permissions.setReadPermission(true);
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        BlobServiceSasSignatureValues sasValues = new BlobServiceSasSignatureValues(
                now.plusSeconds(expirationSeconds), permissions)
                .setStartTime(now.minusMinutes(5))
                .setProtocol(SasProtocol.HTTPS_ONLY);
        if (options.getMethod() == PresignedUrlMethod.GET) {
            if (StringUtils.hasText(options.getResponseContentType())) {
                sasValues.setContentType(options.getResponseContentType());
            }
            if (StringUtils.hasText(options.getResponseContentDisposition())) {
                sasValues.setContentDisposition(options.getResponseContentDisposition());
            }
        }
        String token = blob.generateSas(sasValues);
        return PresignedUrlDto.builder()
                .url(blob.getBlobUrl() + "?" + token)
                .method(options.getMethod())
                .expiresAt(now.plusSeconds(expirationSeconds).toInstant())
                .requiredHeaders(requiredHeaders)
                .build();
    }

    private BlobServiceClient createClient(StorageConfig config) {
        String endpoint = resolveEndpoint(config);
        StorageSharedKeyCredential credentials =
                new StorageSharedKeyCredential(config.getUserName(), config.getPassword());
        BlobServiceClientBuilder builder = new BlobServiceClientBuilder()
                .endpoint(endpoint)
                .credential(credentials);
        String apiVersion = resolveApiVersion(config);
        if (StringUtils.hasText(apiVersion)) {
            builder.serviceVersion(findServiceVersion(apiVersion));
        }
        return builder.buildClient();
    }

    private BlobServiceVersion findServiceVersion(String apiVersion) {
        for (BlobServiceVersion version : BlobServiceVersion.values()) {
            if (version.getVersion().equals(apiVersion)) {
                return version;
            }
        }
        throw new IllegalArgumentException("Unsupported Azure Blob REST API version: " + apiVersion);
    }

    private BlobClient getBlobClient(StorageConfig config, String containerName, String objectName, String versionId) {
        validateObjectParams(containerName, objectName);
        BlobClient blob = getConnection(config).getBlobContainerClient(containerName).getBlobClient(objectName);
        return StringUtils.hasText(versionId) ? blob.getVersionClient(versionId) : blob;
    }

    private FileStorageDto toFileDto(BlobItem item) {
        FileStorageDto dto = new FileStorageDto();
        dto.objectName = item.getName();
        dto.versionID = item.getVersionId();
        dto.currentVersion = Boolean.TRUE.equals(item.isCurrentVersion());
        dto.etag = item.getProperties() == null ? null : item.getProperties().getETag();
        dto.size = item.getProperties() == null || item.getProperties().getContentLength() == null
                ? 0L : item.getProperties().getContentLength();
        OffsetDateTime modified = item.getProperties() == null ? null : item.getProperties().getLastModified();
        if (modified != null) {
            dto.lastModified = modified.toZonedDateTime();
        }
        Map<String, String> tags = item.getTags();
        Map<String, String> metadata = item.getMetadata();
        dto.metadata = metadata == null ? Collections.emptyMap() : new LinkedHashMap<>(metadata);
        dto.tags = tags == null ? Collections.emptyList()
                : tags.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.toList());
        return dto;
    }

    private boolean matches(List<String> objectTags, Map<String, String> requestedTags,
                            IEnumLogicalOperator.Types condition) {
        Map<String, String> available = new LinkedHashMap<>();
        if (objectTags != null) {
            for (String tag : objectTags) {
                int separator = tag.indexOf('=');
                if (separator > 0) {
                    available.put(tag.substring(0, separator), tag.substring(separator + 1));
                }
            }
        }
        if (condition == IEnumLogicalOperator.Types.OR) {
            return requestedTags.entrySet().stream()
                    .anyMatch(entry -> entry.getValue().equals(available.get(entry.getKey())));
        }
        return requestedTags.entrySet().stream()
                .allMatch(entry -> entry.getValue().equals(available.get(entry.getKey())));
    }

    private Map<String, String> validateTags(Map<String, String> tags) {
        if (tags.size() > 10) {
            throw new IllegalArgumentException("Azure Blob supports at most 10 tags per object");
        }
        Map<String, String> validated = new LinkedHashMap<>();
        tags.forEach((key, value) -> {
            if (!StringUtils.hasText(key) || value == null) {
                throw new IllegalArgumentException("Tag keys must be non-empty and values cannot be null");
            }
            validated.put(key, value);
        });
        return validated;
    }

    private String resolveEndpoint(StorageConfig config) {
        String configuredEndpoint = config.getType() == IEnumStorage.Types.AZURE_STACK
                ? storageProperties.getProviders().getAzureStack().getEndpoint()
                : storageProperties.getProviders().getAzureBlob().getEndpoint();
        String endpoint = StringUtils.hasText(config.getUrl()) ? config.getUrl() : configuredEndpoint;
        if (!StringUtils.hasText(endpoint)) {
            throw new IllegalArgumentException("Azure Blob endpoint is required in StorageConfig or sms.storage.providers");
        }
        return endpoint;
    }

    private String resolveApiVersion(StorageConfig config) {
        if (StringUtils.hasText(config.getApiVersion())) {
            return config.getApiVersion().trim();
        }
        String configuredVersion = config.getType() == IEnumStorage.Types.AZURE_STACK
                ? storageProperties.getProviders().getAzureStack().getApiVersion()
                : storageProperties.getProviders().getAzureBlob().getApiVersion();
        if (config.getType() == IEnumStorage.Types.AZURE_STACK && !StringUtils.hasText(configuredVersion)) {
            throw new IllegalArgumentException("Azure Stack requires apiVersion in StorageConfig or sms.storage.providers");
        }
        return configuredVersion;
    }

    private void validateConfig(StorageConfig config) {
        if (config == null || !StringUtils.hasText(config.getTenant())
                || !StringUtils.hasText(config.getUserName()) || !StringUtils.hasText(config.getPassword())) {
            throw new IllegalArgumentException("Azure Blob configuration requires tenant, account name and shared key");
        }
        resolveEndpoint(config);
        resolveApiVersion(config);
    }

    private void validateContainerName(String containerName) {
        if (!StringUtils.hasText(containerName)) {
            throw new IllegalArgumentException("Container name cannot be empty");
        }
    }

    private void validateObjectParams(String containerName, String objectName) {
        validateContainerName(containerName);
        if (!StringUtils.hasText(objectName)) {
            throw new IllegalArgumentException("Object name cannot be empty");
        }
    }
}

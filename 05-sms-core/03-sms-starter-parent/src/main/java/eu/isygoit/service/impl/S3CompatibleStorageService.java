package eu.isygoit.service.impl;

import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.MultipartUploadCompletionDto;
import eu.isygoit.dto.data.MultipartUploadDto;
import eu.isygoit.dto.data.MultipartUploadPartRequestDto;
import eu.isygoit.dto.data.MultipartUploadPartUrlDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.ObjectStoragePageDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.s3.api.IAWSS3ApiService;
import eu.isygoit.s3.config.S3Config;
import eu.isygoit.s3.object.FileStorage;
import eu.isygoit.s3.object.MetaData;
import eu.isygoit.s3.object.S3PresignedUrlOptions;
import eu.isygoit.service.IObjectStorageService;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.services.s3.model.Bucket;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;

import java.io.InputStream;
import java.time.ZoneId;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Common SMS adapter for providers exposing an S3-compatible API.
 */
public class S3CompatibleStorageService implements IObjectStorageService {

    private final IAWSS3ApiService s3ApiService;
    private final S3ConfigMapper s3ConfigMapper;
    private final FileStorageMapper fileStorageMapper;
    private final SmsStorageProperties storageProperties;

    protected S3CompatibleStorageService(IAWSS3ApiService s3ApiService,
                                         S3ConfigMapper s3ConfigMapper,
                                         FileStorageMapper fileStorageMapper,
                                         SmsStorageProperties storageProperties) {
        this.s3ApiService = s3ApiService;
        this.s3ConfigMapper = s3ConfigMapper;
        this.fileStorageMapper = fileStorageMapper;
        this.storageProperties = storageProperties;
    }

    @Override
    public void upload(StorageConfig config, String bucketName, String path, Map<String, String> tags,
                       MultipartFile multipartFile) {
        upload(config, bucketName, path,
                multipartFile == null ? null : multipartFile.getOriginalFilename(), tags, multipartFile);
    }

    @Override
    public void upload(StorageConfig config, String bucketName, String path, String fileName,
                       Map<String, String> tags, MultipartFile multipartFile) {
        try {
            if (multipartFile == null || !StringUtils.hasText(fileName)) {
                throw new IllegalArgumentException("Multipart file and destination filename are required");
            }
            String normalizedPath = path == null ? "" : path.replaceAll("^/+|/+$", "");
            MetaData metadata = MetaData.builder()
                    .bucketName(normalizeBucketName(bucketName))
                    .path(normalizedPath)
                    .objectName(fileName)
                    .tags(tags)
                    .contentType(multipartFile.getContentType())
                    .build();
            s3ApiService.uploadFile(toS3Config(config), metadata, multipartFile);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public byte[] download(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            return s3ApiService.getObject(toS3Config(config), normalizeBucketName(bucketName), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public InputStream downloadStream(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            return s3ApiService.getObjectStream(
                    toS3Config(config), normalizeBucketName(bucketName), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deleteFile(StorageConfig config, String bucketName, String fileName) {
        try {
            s3ApiService.deleteObject(toS3Config(config), normalizeBucketName(bucketName), fileName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags,
                                                IEnumLogicalOperator.Types condition) {
        try {
            List<FileStorage> objects = s3ApiService.getObjectByTags(
                    toS3Config(config), normalizeBucketName(bucketName), tags, condition);
            return objects.stream().map(fileStorageMapper::entityToDto).collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            s3ApiService.updateTags(toS3Config(config), normalizeBucketName(bucketName), objectName, tags);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            List<FileStorage> objects = s3ApiService.getObjects(toS3Config(config), normalizeBucketName(bucketName));
            return objects.stream().map(fileStorageMapper::entityToDto).collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public ObjectStoragePageDto getObjectsPage(StorageConfig config, String bucketName, int pageSize, String cursor) {
        if (pageSize < 1 || pageSize > 500) {
            throw new IllegalArgumentException("Page size must be between 1 and 500");
        }
        try {
            var request = ListObjectsV2Request.builder()
                    .bucket(normalizeBucketName(bucketName))
                    .maxKeys(pageSize)
                    .continuationToken(StringUtils.hasText(cursor) ? cursor : null)
                    .build();
            var response = s3ApiService.getConnection(toS3Config(config)).listObjectsV2(request);
            if (response.isTruncated() && !StringUtils.hasText(response.nextContinuationToken())) {
                throw new IllegalStateException("S3 listing response was truncated without a continuation token");
            }
            List<FileStorageDto> content = response.contents().stream().map(object -> {
                FileStorageDto dto = new FileStorageDto();
                dto.objectName = object.key();
                dto.size = object.size();
                dto.etag = object.eTag();
                dto.lastModified = object.lastModified().atZone(ZoneId.systemDefault());
                dto.currentVersion = true;
                return dto;
            }).collect(Collectors.toList());
            return ObjectStoragePageDto.builder()
                    .content(content)
                    .nextCursor(response.isTruncated() ? response.nextContinuationToken() : null)
                    .hasMore(response.isTruncated())
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException("Unable to list the requested object page", e);
        }
    }

    @Override
    public void deleteObjects(StorageConfig config, String bucketName, List<ObjectDeleteRequestDto> objects) {
        try {
            if (objects == null || objects.isEmpty()) {
                throw new IllegalArgumentException("Objects list cannot be null or empty");
            }
            if (objects.stream().anyMatch(object -> object == null || !StringUtils.hasText(object.getObjectName()))) {
                throw new IllegalArgumentException("Every deletion request must contain an object name");
            }
            List<DeleteObjectRequest> requests = objects.stream()
                    .map(object -> DeleteObjectRequest.builder()
                            .key(object.getObjectName())
                            .versionId(object.getVersionId())
                            .build())
                    .collect(Collectors.toList());
            s3ApiService.deleteObjects(toS3Config(config), normalizeBucketName(bucketName), requests);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void saveBuckets(StorageConfig config, String bucketName) {
        try {
            s3ApiService.makeBucket(toS3Config(config), normalizeBucketName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean status) {
        try {
            s3ApiService.setVersioningBucket(toS3Config(config), normalizeBucketName(bucketName), status);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deletebucket(StorageConfig config, String bucketName) {
        try {
            s3ApiService.deleteBucket(toS3Config(config), normalizeBucketName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<BucketDto> getBuckets(StorageConfig config) {
        try {
            List<Bucket> buckets = s3ApiService.getBuckets(toS3Config(config));
            return buckets.stream()
                    .map(bucket -> BucketDto.builder()
                            .name(bucket.name())
                            .creationDate(bucket.creationDate() == null
                                    ? null
                                    : bucket.creationDate().atZone(ZoneId.systemDefault()).toLocalDateTime())
                            .build())
                    .collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public StorageObjectMetadataDto getMetaData(StorageConfig config, String bucketName, String objectName, String versionID) {
        try {
            MetaData metadata = s3ApiService.getMetaData(
                    toS3Config(config), normalizeBucketName(bucketName), objectName, versionID);
            return StorageObjectMetadataDto.builder()
                    .bucketName(metadata.getBucketName())
                    .objectName(metadata.getObjectName())
                    .size(metadata.getSize())
                    .contentType(metadata.getContentType())
                    .etag(metadata.getEtag())
                    .versionID(metadata.getVersionID())
                    .currentVersion(metadata.isCurrentVersion())
                    .tags(metadata.getTags())
                    .metadata(Collections.emptyMap())
                    .lastModified(metadata.getLastModified())
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public String getPresignedUrl(StorageConfig config, String bucketName, String objectName) {
        try {
            return getPresignedUrl(config, bucketName, objectName, new PresignedUrlRequestDto()).getUrl();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public PresignedUrlDto getPresignedUrl(StorageConfig config, String bucketName, String objectName,
                                           PresignedUrlRequestDto options) {
        try {
            if (options == null) {
                throw new IllegalArgumentException("Presigned URL options cannot be null");
            }
            long expirationSeconds = options.validateAndGetExpirationSeconds(
                    storageProperties.getDefaultExpirationSeconds(), storageProperties.getMaximumExpirationSeconds());
            S3PresignedUrlOptions s3Options = S3PresignedUrlOptions.builder()
                    .method(S3PresignedUrlOptions.Method.valueOf(options.getMethod().name()))
                    .expirationSeconds(expirationSeconds)
                    .versionId(options.getVersionId())
                    .contentType(options.getContentType())
                    .responseContentType(options.getResponseContentType())
                    .responseContentDisposition(options.getResponseContentDisposition())
                    .build();
            String url = s3ApiService.getPresignedObjectUrl(
                    toS3Config(config), normalizeBucketName(bucketName), objectName, s3Options);
            Map<String, String> requiredHeaders = StringUtils.hasText(options.getContentType())
                    ? Collections.singletonMap("Content-Type", options.getContentType())
                    : Collections.emptyMap();
            return PresignedUrlDto.builder()
                    .url(url)
                    .method(options.getMethod())
                    .expiresAt(Instant.now().plusSeconds(expirationSeconds))
                    .requiredHeaders(requiredHeaders)
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public boolean supportsMultipartUpload(StorageConfig config) {
        return true;
    }

    @Override
    public MultipartUploadDto initiateMultipartUpload(StorageConfig config, String bucketName, String objectName) {
        try {
            if (!StringUtils.hasText(objectName)) {
                throw new IllegalArgumentException("Object name is required");
            }
            String uploadId = s3ApiService.initiateMultipartUpload(
                    toS3Config(config), normalizeBucketName(bucketName), objectName);
            return MultipartUploadDto.builder().uploadId(uploadId).build();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public MultipartUploadPartUrlDto getMultipartUploadPartUrl(StorageConfig config, String bucketName,
                                                                MultipartUploadPartRequestDto request) {
        try {
            if (request == null || !StringUtils.hasText(request.getObjectName())
                    || !StringUtils.hasText(request.getUploadId())) {
                throw new IllegalArgumentException("Multipart upload request requires object name and upload ID");
            }
            long expirationSeconds = request.getExpirationSeconds() == null
                    ? storageProperties.getDefaultExpirationSeconds()
                    : request.getExpirationSeconds();
            if (expirationSeconds < 1
                    || expirationSeconds > PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS) {
                throw new IllegalArgumentException("Multipart URL expiration must be between 1 and 604800 seconds");
            }
            expirationSeconds = Math.min(expirationSeconds, storageProperties.getMaximumExpirationSeconds());
            String url = s3ApiService.getPresignedUploadPartUrl(toS3Config(config),
                    normalizeBucketName(bucketName), request.getObjectName(), request.getUploadId(),
                    request.getPartNumber(), expirationSeconds);
            return MultipartUploadPartUrlDto.builder()
                    .url(url)
                    .partNumber(request.getPartNumber())
                    .expiresAt(Instant.now().plusSeconds(expirationSeconds))
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void completeMultipartUpload(StorageConfig config, String bucketName,
                                        MultipartUploadCompletionDto request) {
        try {
            if (request == null || !StringUtils.hasText(request.getObjectName())
                    || !StringUtils.hasText(request.getUploadId()) || request.getParts() == null
                    || request.getParts().isEmpty()) {
                throw new IllegalArgumentException("Multipart completion requires object name, upload ID and parts");
            }
            if (request.getParts().stream().anyMatch(part -> part == null
                    || part.getPartNumber() < 1 || part.getPartNumber() > 10000
                    || !StringUtils.hasText(part.getEtag()))
                    || request.getParts().stream().map(MultipartUploadCompletionDto.Part::getPartNumber)
                    .distinct().count() != request.getParts().size()) {
                throw new IllegalArgumentException("Multipart parts must have unique valid numbers and ETags");
            }
            List<CompletedPart> parts = request.getParts().stream()
                    .sorted(java.util.Comparator.comparingInt(MultipartUploadCompletionDto.Part::getPartNumber))
                    .map(part -> CompletedPart.builder()
                            .partNumber(part.getPartNumber())
                            .eTag(part.getEtag())
                            .build())
                    .collect(Collectors.toList());
            s3ApiService.completeMultipartUpload(toS3Config(config), normalizeBucketName(bucketName),
                    request.getObjectName(), request.getUploadId(), parts);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void abortMultipartUpload(StorageConfig config, String bucketName, String objectName, String uploadId) {
        try {
            s3ApiService.abortMultipartUpload(toS3Config(config), normalizeBucketName(bucketName),
                    objectName, uploadId);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    private S3Config toS3Config(StorageConfig config) {
        S3Config s3Config = s3ConfigMapper.entityToDto(config);
        SmsStorageProperties.S3 defaults = storageProperties.getProviders().getS3Defaults(config.getType());
        if (!StringUtils.hasText(s3Config.getUrl())) {
            s3Config.setUrl(defaults.getEndpoint());
        }
        s3Config.setDefaultRegion(defaults.getDefaultRegion());
        s3Config.setForcePathStyle(defaults.getForcePathStyle());
        return s3Config;
    }

    private String normalizeBucketName(String bucketName) {
        return bucketName == null ? null : bucketName.toLowerCase(Locale.ROOT);
    }
}

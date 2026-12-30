package eu.isygoit.service.impl;

import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.ObjectStoragePageDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlMethod;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.enums.IEnumStorage;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.s3.config.S3Config;
import eu.isygoit.s3.object.FileStorage;
import eu.isygoit.s3.object.MetaData;
import eu.isygoit.s3.object.S3PresignedUrlOptions;
import eu.isygoit.service.IObjectStorageService;
import eu.isygoit.service.ISmsAIStorApiService;
import io.minio.messages.Bucket;
import io.minio.messages.DeleteObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The type AIStor storage service.
 */
@Slf4j
@Service("AIStorStorageService")
@Transactional
public class AIStorStorageService implements IObjectStorageService {

    @Autowired
    private ISmsAIStorApiService aiStorService;

    @Autowired
    private S3ConfigMapper s3ConfigMapper;

    @Autowired
    private FileStorageMapper fileStorageMapper;

    @Autowired
    private SmsStorageProperties storageProperties;

    @Override
    public void upload(StorageConfig config, String bucketName, String path, Map<String, String> tags, MultipartFile multipartFile) {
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
            log.info("Uploading file to bucket: {}, path: {}, fileName: {}", bucketName, path, fileName);

            // Build MetaData
            MetaData metaData = MetaData.builder()
                    .bucketName(bucketName)
                    .path(path)
                    .objectName(fileName)
                    .tags(tags)
                    .contentType(multipartFile.getContentType())
                    .build();

            S3Config s3Config = toS3Config(config);

            // Perform upload
            MetaData result = aiStorService.uploadFile(s3Config, metaData, multipartFile);

            log.info("Upload completed. ETag: {}, VersionID: {}", result.getEtag(), result.getVersionID());
        } catch (Exception e) {
            log.error("Upload failed", e);
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public byte[] download(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            S3Config s3Config = toS3Config(config);
            return aiStorService.getObject(s3Config, bucketName.toLowerCase(), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public InputStream downloadStream(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            S3Config s3Config = toS3Config(config);
            return aiStorService.getObjectStream(s3Config, bucketName.toLowerCase(), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deleteFile(StorageConfig config, String bucketName, String fileName) {
        try {
            S3Config s3Config = toS3Config(config);
            aiStorService.deleteObject(s3Config, bucketName.toLowerCase(), fileName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            S3Config s3Config = toS3Config(config);
            aiStorService.updateTags(s3Config, bucketName.toLowerCase(), objectName, tags);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName,
                                                Map<String, String> tags, IEnumLogicalOperator.Types condition) {
        try {
            S3Config s3Config = toS3Config(config);
            String safeBucketName = bucketName != null ? bucketName.toLowerCase() : null;
            List<FileStorage> fileStorageList = aiStorService.getObjectByTags(s3Config, safeBucketName, tags, condition);
            return fileStorageList.stream()
                    .map(fileStorageMapper::entityToDto)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            S3Config s3Config = toS3Config(config);
            List<FileStorage> fileStorageList = aiStorService.getObjects(s3Config, bucketName.toLowerCase());
            return fileStorageList.stream()
                    .map(fileStorageMapper::entityToDto)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public ObjectStoragePageDto getObjectsPage(StorageConfig config, String bucketName, int pageSize, String cursor) {
        validatePageRequest(pageSize);
        try {
            Iterable<io.minio.Result<io.minio.messages.Item>> results = aiStorService
                    .getConnection(toS3Config(config))
                    .listObjects(io.minio.ListObjectsArgs.builder()
                            .bucket(bucketName.toLowerCase())
                            .recursive(true)
                            .startAfter(StringUtils.hasText(cursor) ? cursor : null)
                            .maxKeys(pageSize + 1)
                            .build());
            List<FileStorageDto> content = new java.util.ArrayList<>(pageSize);
            String nextCursor = null;
            boolean hasMore = false;
            for (io.minio.Result<io.minio.messages.Item> result : results) {
                io.minio.messages.Item item = result.get();
                if (content.size() == pageSize) {
                    hasMore = true;
                    break;
                }
                FileStorage file = new FileStorage();
                file.objectName = item.objectName();
                file.size = item.size();
                file.etag = item.etag();
                file.lastModified = item.lastModified();
                file.currentVersion = true;
                content.add(fileStorageMapper.entityToDto(file));
                nextCursor = item.objectName();
            }
            return ObjectStoragePageDto.builder()
                    .content(content)
                    .nextCursor(hasMore ? nextCursor : null)
                    .hasMore(hasMore)
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException("Unable to list the requested object page", e);
        }
    }

    private void validatePageRequest(int pageSize) {
        if (pageSize < 1 || pageSize > 500) {
            throw new IllegalArgumentException("Page size must be between 1 and 500");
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
            S3Config s3Config = toS3Config(config);
            List<DeleteObject> providerObjects = objects.stream()
                    .map(object -> new DeleteObject(object.getObjectName(), object.getVersionId()))
                    .collect(Collectors.toList());
            aiStorService.deleteObjects(s3Config, bucketName.toLowerCase(), providerObjects);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void saveBuckets(StorageConfig config, String bucketName) {
        try {
            S3Config s3Config = toS3Config(config);
            aiStorService.makeBucket(s3Config, bucketName.toLowerCase());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean status) {
        try {
            S3Config s3Config = toS3Config(config);
            aiStorService.setVersioningBucket(s3Config, bucketName.toLowerCase(), status);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deletebucket(StorageConfig config, String bucketName) {
        try {
            S3Config s3Config = toS3Config(config);
            aiStorService.deleteBucket(s3Config, bucketName.toLowerCase());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<BucketDto> getBuckets(StorageConfig config) {
        try {
            S3Config s3Config = toS3Config(config);
            List<Bucket> buckets = aiStorService.getBuckets(s3Config);
            return buckets.stream().map(bucket -> BucketDto.builder()
                            .name(bucket.name())
                            .creationDate(bucket.creationDate().toLocalDateTime())
                            //.bucketRegion(bucket.region())
                            //.bucketArn(bucket.arn())
                            .build())
                    .collect(Collectors.toList());
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public StorageObjectMetadataDto getMetaData(StorageConfig config, String lowerCase, String objectName, String versionID) {
        try {
            S3Config s3Config = toS3Config(config);
            MetaData metadata = aiStorService.getMetaData(s3Config, lowerCase, objectName, versionID);
            return StorageObjectMetadataDto.builder()
                    .bucketName(metadata.getBucketName())
                    .objectName(metadata.getObjectName())
                    .size(metadata.getSize())
                    .contentType(metadata.getContentType())
                    .etag(metadata.getEtag())
                    .versionID(metadata.getVersionID())
                    .currentVersion(metadata.isCurrentVersion())
                    .tags(metadata.getTags())
                    .lastModified(metadata.getLastModified())
                    .build();
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public String getPresignedUrl(StorageConfig config, String lowerCase, String objectName) {
        try {
            return getPresignedUrl(config, lowerCase, objectName, new PresignedUrlRequestDto()).getUrl();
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
            String url = aiStorService.getPresignedObjectUrl(
                    toS3Config(config), bucketName, objectName, s3Options);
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

    private S3Config toS3Config(StorageConfig config) {
        S3Config s3Config = s3ConfigMapper.entityToDto(config);
        SmsStorageProperties.S3 defaults = storageProperties.getProviders().getS3Defaults(IEnumStorage.Types.AISTOR);
        if (!StringUtils.hasText(s3Config.getUrl())) {
            s3Config.setUrl(defaults.getEndpoint());
        }
        return s3Config;
    }
}

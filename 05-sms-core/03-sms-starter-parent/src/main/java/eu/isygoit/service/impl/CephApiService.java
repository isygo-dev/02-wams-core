package eu.isygoit.service.impl;


import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.s3.object.MetaData;
import eu.isygoit.service.ICephApiService;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.DeleteError;
import io.minio.messages.DeleteObject;
import io.minio.messages.Item;
import io.minio.messages.Tags;
import io.minio.messages.VersioningConfiguration;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;


/**
 * The type Ceph api service.
 */
@Slf4j
@Service
@Transactional
public class CephApiService implements ICephApiService {

    @Autowired
    private Map<String, MinioClient> s3SdkClientMap;

    /**
     * Gets connection.
     *
     * @param config the config
     * @return the connection
     */
    public MinioClient getConnection(StorageConfig config) {
        validateConfig(config);
        if (s3SdkClientMap.containsKey(config.getTenant())) {
            return s3SdkClientMap.get(config.getTenant());
        }
        try {
            MinioClient s3Client = MinioClient.builder()
                    .credentials(config.getUserName(), config.getPassword())
                    .endpoint(config.getUrl())
                    .build();
            s3SdkClientMap.put(config.getTenant(), s3Client);
            return s3Client;
        } catch (Exception e) {
            log.error("Failed to create Ceph S3 client for tenant: {}", config.getTenant(), e);
            throw new ObjectStorageException("Failed to initialize Ceph S3 client", e);
        }
    }

    private boolean bucketExist(StorageConfig config, String bucketName) {
        try {
            validateBucketName(bucketName);
            MinioClient s3Client = this.getConnection(config);
            return s3Client.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        } catch (Exception e) {
            log.error("Failed to check Ceph bucket existence: {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void makeBucket(StorageConfig config, String bucketName) {
        try {
            validateBucketName(bucketName);
            if (!this.bucketExist(config, bucketName)) {
                MinioClient s3Client = this.getConnection(config);
                s3Client.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            }
        } catch (Exception e) {
            log.error("Failed to create Ceph bucket: {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void uploadFile(StorageConfig config, String bucketName, String objectName, MultipartFile multipartFile, Map<String, String> tag) {
        try {
            validateObjectParams(bucketName, objectName);
            if (multipartFile == null || multipartFile.isEmpty()) {
                throw new IllegalArgumentException("Multipart file cannot be null or empty");
            }
            MinioClient s3Client = this.getConnection(config);
            if (!this.bucketExist(config, bucketName)) {
                this.makeBucket(config, bucketName);
            }

            PutObjectArgs.Builder args = PutObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .contentType(StringUtils.hasText(multipartFile.getContentType())
                            ? multipartFile.getContentType() : "application/octet-stream");
            if (tag != null && !tag.isEmpty()) {
                args.tags(tag);
            }
            try (InputStream inputStream = multipartFile.getInputStream()) {
                s3Client.putObject(args.stream(inputStream, multipartFile.getSize(), -1).build());
            }
        } catch (Exception e) {
            log.error("Failed to upload object {} to Ceph bucket {}", objectName, bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public byte[] getObject(StorageConfig config, String bucketName, String objectName) {
        return getObject(config, bucketName, objectName, null);
    }

    @Override
    public byte[] getObject(StorageConfig config, String bucketName, String objectName, String versionID) {
        try {
            validateObjectParams(bucketName, objectName);
            MinioClient s3Client = this.getConnection(config);
            GetObjectArgs.Builder args = GetObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName);
            if (StringUtils.hasText(versionID)) {
                args.versionId(versionID);
            }
            try (InputStream stream = s3Client.getObject(args.build())) {
                return IOUtils.toByteArray(stream);
            }
        } catch (Exception e) {
            log.error("Failed to download Ceph object {} from bucket {}", objectName, bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public String getPresignedObjectUrl(StorageConfig config, String bucketName, String objectName) {
        try {
            validateObjectParams(bucketName, objectName);
            MinioClient s3Client = this.getConnection(config);
            return s3Client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucketName)
                    .object(objectName)
                    .expiry(2, TimeUnit.HOURS)
                    .build());
        } catch (Exception e) {
            log.error("Failed to generate Ceph presigned URL for object {}", objectName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void deleteObject(StorageConfig config, String bucketName, String objectName) {

        try {
            validateObjectParams(bucketName, objectName);
            MinioClient s3Client = this.getConnection(config);
            s3Client.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName)
                    .build());
        } catch (Exception e) {
            log.error("Failed to delete Ceph object {} from bucket {}", objectName, bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean status) {
        try {
            validateBucketName(bucketName);
            if (!bucketExist(config, bucketName)) {
                makeBucket(config, bucketName);
            }
            VersioningConfiguration versioningConfiguration = new VersioningConfiguration(
                    status ? VersioningConfiguration.Status.ENABLED : VersioningConfiguration.Status.SUSPENDED,
                    true);
            getConnection(config).setBucketVersioning(SetBucketVersioningArgs.builder()
                    .bucket(bucketName)
                    .config(versioningConfiguration)
                    .build());
        } catch (Exception e) {
            log.error("Failed to set Ceph bucket versioning for bucket {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags, IEnumLogicalOperator.Types condition) {
        try {
            validateBucketName(bucketName);
            if (tags == null || tags.isEmpty()) {
                throw new IllegalArgumentException("Tags cannot be null or empty");
            }
            if (condition == null) {
                throw new IllegalArgumentException("Tag matching condition cannot be null");
            }
            List<FileStorageDto> matchingObjects = new ArrayList<>();
            List<FileStorageDto> allObjects = this.getObjects(config, bucketName);
            MinioClient s3Client = this.getConnection(config);

            for (FileStorageDto object : allObjects) {
                Tags tagsList = s3Client.getObjectTags(GetObjectTagsArgs.builder().
                        bucket(bucketName).
                        object(object.objectName)
                        .build());

                Map<String, String> objectTags = tagsList.get();
                boolean accepted = condition == IEnumLogicalOperator.Types.AND
                        ? objectTags.entrySet().containsAll(tags.entrySet())
                        : tags.entrySet().stream().anyMatch(entry ->
                        entry.getValue().equals(objectTags.get(entry.getKey())));
                if (accepted) {
                    object.tags = tags.entrySet().stream()
                            .filter(entry -> entry.getValue().equals(objectTags.get(entry.getKey())))
                            .map(Map.Entry::getValue)
                            .distinct()
                            .toList();
                    matchingObjects.add(object);
                }
            }
            return matchingObjects;

        } catch (Exception e) {
            log.error("Failed to filter Ceph objects by tags in bucket {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            validateBucketName(bucketName);
            MinioClient s3Client = this.getConnection(config);
            Iterable<Result<Item>> results = s3Client.listObjects(ListObjectsArgs.builder()
                    .bucket(bucketName)
                    .recursive(true)
                    .includeVersions(true)
                    .build());
            List<FileStorageDto> listFileStorageDto = new ArrayList<>();
            for (Result<Item> result : results) {
                FileStorageDto fileObject = new FileStorageDto();
                Item item = result.get();
                fileObject.objectName = item.objectName();
                fileObject.size = item.size();
                fileObject.etag = item.etag();
                fileObject.lastModified = item.lastModified();
                fileObject.versionID = item.versionId();
                fileObject.currentVersion = item.isLatest();
                listFileStorageDto.add(fileObject);
            }
            return listFileStorageDto;

        } catch (Exception e) {
            log.error("Failed to list objects in Ceph bucket {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            validateObjectParams(bucketName, objectName);
            if (tags == null) {
                throw new IllegalArgumentException("Tags cannot be null");
            }
            MinioClient s3Client = this.getConnection(config);
            s3Client.setObjectTags(
                    SetObjectTagsArgs.builder()
                            .bucket(bucketName)
                            .object(objectName)
                            .tags(tags)
                            .build());

        } catch (Exception e) {
            log.error("Failed to update tags for Ceph object {} in bucket {}", objectName, bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void deleteObjects(StorageConfig config, String bucketName, List<DeleteObject> objects) {

        try {
            validateBucketName(bucketName);
            if (objects == null || objects.isEmpty()) {
                throw new IllegalArgumentException("Objects list cannot be null or empty");
            }
            MinioClient s3Client = this.getConnection(config);
            Iterable<Result<DeleteError>> results = s3Client.removeObjects(
                    RemoveObjectsArgs.builder().bucket(bucketName).objects(objects).build());

            List<String> errors = new ArrayList<>();
            for (Result<DeleteError> result : results) {
                DeleteError error = result.get();
                errors.add(error.objectName() + ": " + error.message());
            }
            if (!errors.isEmpty()) {
                throw new ObjectStorageException("Failed to delete Ceph objects: " + String.join("; ", errors));
            }
        } catch (Exception e) {
            log.error("Failed to delete multiple objects from Ceph bucket {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public void deletebucket(StorageConfig config, String bucketName) {

        try {
            validateBucketName(bucketName);
            MinioClient s3Client = this.getConnection(config);
            if (bucketExist(config, bucketName)) {
                s3Client.removeBucket(RemoveBucketArgs.builder().bucket(bucketName).build());
            }

        } catch (Exception e) {
            log.error("Failed to delete Ceph bucket {}", bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    public List<BucketDto> getBuckets(StorageConfig config) {

        try {
            validateConfig(config);
            MinioClient s3Client = this.getConnection(config);
            return s3Client.listBuckets().stream().map(b -> BucketDto.builder()
                    .name(b.name())
                    .creationDate(b.creationDate() != null ? b.creationDate().toLocalDateTime() : null)
                    .build()).collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Failed to list Ceph buckets for tenant {}", config != null ? config.getTenant() : null, e);
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public MetaData getMetaData(StorageConfig config, String bucketName, String objectName, String versionID) {
        try {
            validateObjectParams(bucketName, objectName);
            MinioClient s3Client = this.getConnection(config);
            StatObjectArgs.Builder statArgs = StatObjectArgs.builder()
                    .bucket(bucketName)
                    .object(objectName);
            GetObjectTagsArgs.Builder tagArgs = GetObjectTagsArgs.builder()
                    .bucket(bucketName)
                    .object(objectName);
            if (StringUtils.hasText(versionID)) {
                statArgs.versionId(versionID);
                tagArgs.versionId(versionID);
            }
            StatObjectResponse stat = s3Client.statObject(statArgs.build());
            Map<String, String> objectTags = s3Client.getObjectTags(tagArgs.build()).get();
            return MetaData.builder()
                    .bucketName(bucketName)
                    .objectName(objectName)
                    .size(stat.size())
                    .contentType(stat.contentType())
                    .etag(stat.etag())
                    .versionID(stat.versionId())
                    .currentVersion(!StringUtils.hasText(versionID))
                    .lastModified(stat.lastModified() != null ? stat.lastModified().toString() : null)
                    .tags(objectTags)
                    .build();
        } catch (Exception e) {
            log.error("Failed to retrieve metadata for Ceph object {} in bucket {}", objectName, bucketName, e);
            throw new ObjectStorageException(e);
        }
    }

    private void validateConfig(StorageConfig config) {
        if (config == null || !StringUtils.hasText(config.getTenant())
                || !StringUtils.hasText(config.getUrl())
                || !StringUtils.hasText(config.getUserName())
                || !StringUtils.hasText(config.getPassword())) {
            throw new IllegalArgumentException("Invalid Ceph storage configuration");
        }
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

}

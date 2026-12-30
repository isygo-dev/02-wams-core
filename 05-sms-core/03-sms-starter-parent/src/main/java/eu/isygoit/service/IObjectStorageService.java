package eu.isygoit.service;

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
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.model.StorageConfig;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The interface Object storage service.
 */
public interface IObjectStorageService {

    /**
     * Upload.
     *
     * @param config        the config
     * @param bucketName    the bucket name
     * @param path          the path
     * @param tags          the tags
     * @param multipartFile the multipart file
     */
    void upload(StorageConfig config, String bucketName, String path, Map<String, String> tags, MultipartFile multipartFile);

    default void upload(StorageConfig config, String bucketName, String path, String fileName,
                        Map<String, String> tags, MultipartFile multipartFile) {
        upload(config, bucketName, path, tags, multipartFile);
    }

    /**
     * Download byte [ ].
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param fileName   the file name
     * @param versionID  the version id
     * @return the byte [ ]
     */
    byte[] download(StorageConfig config, String bucketName, String fileName, String versionID);

    default InputStream downloadStream(StorageConfig config, String bucketName, String fileName, String versionID) {
        return new java.io.ByteArrayInputStream(download(config, bucketName, fileName, versionID));
    }

    /**
     * Delete file.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param fileName   the file name
     */
    void deleteFile(StorageConfig config, String bucketName, String fileName);

    /**
     * Gets object by tags.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param tags       the tags
     * @param condition  the condition
     * @return the object by tags
     */
    List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags, IEnumLogicalOperator.Types condition);

    /**
     * Update tags.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param objectName the object name
     * @param tags       the tags
     */
    void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags);

    /**
     * Gets objects.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @return the objects
     */
    List<FileStorageDto> getObjects(StorageConfig config, String bucketName);

    ObjectStoragePageDto getObjectsPage(StorageConfig config, String bucketName, int pageSize, String cursor);

    /**
     * Delete objects.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param objects    the objects
     */
    void deleteObjects(StorageConfig config, String bucketName, List<ObjectDeleteRequestDto> objects);

    /**
     * Save buckets.
     *
     * @param config     the config
     * @param bucketName the bucket name
     */
    void saveBuckets(StorageConfig config, String bucketName);

    /**
     * Sets versioning bucket.
     *
     * @param config     the config
     * @param bucketName the bucket name
     * @param status     the status
     */
    void setVersioningBucket(StorageConfig config, String bucketName, boolean status);

    /**
     * Deletebucket.
     *
     * @param config     the config
     * @param bucketName the bucket name
     */
    void deletebucket(StorageConfig config, String bucketName);

    /**
     * Gets buckets.
     *
     * @param config the config
     * @return the buckets
     */
    List<BucketDto> getBuckets(StorageConfig config);

    StorageObjectMetadataDto getMetaData(StorageConfig config, String bucketName, String objectName, String versionID);

    String getPresignedUrl(StorageConfig config, String lowerCase, String objectName);

    default boolean supportsMultipartUpload(StorageConfig config) {
        return false;
    }

    default MultipartUploadDto initiateMultipartUpload(StorageConfig config, String bucketName, String objectName) {
        throw new UnsupportedOperationException("Multipart uploads are not supported by this storage provider");
    }

    default MultipartUploadPartUrlDto getMultipartUploadPartUrl(StorageConfig config, String bucketName,
                                                                 MultipartUploadPartRequestDto request) {
        throw new UnsupportedOperationException("Multipart uploads are not supported by this storage provider");
    }

    default void completeMultipartUpload(StorageConfig config, String bucketName,
                                         MultipartUploadCompletionDto request) {
        throw new UnsupportedOperationException("Multipart uploads are not supported by this storage provider");
    }

    default void abortMultipartUpload(StorageConfig config, String bucketName, String objectName, String uploadId) {
        throw new UnsupportedOperationException("Multipart uploads are not supported by this storage provider");
    }

    /**
     * Generates a presigned URL with explicit request options. Providers that do not yet
     * support the requested options may only fall back to the historical GET URL behavior.
     *
     * @param config     the storage configuration
     * @param bucketName the bucket name
     * @param objectName the complete object key
     * @param options    the requested method, expiry and response options
     * @return the URL and the details required to use it
     */
    default PresignedUrlDto getPresignedUrl(StorageConfig config, String bucketName, String objectName,
                                            PresignedUrlRequestDto options) {
        if (options == null) {
            throw new IllegalArgumentException("Presigned URL options cannot be null");
        }
        long expirationSeconds = options.validateAndGetExpirationSeconds();
        if (!options.isLegacyDownloadRequest()) {
            throw new UnsupportedOperationException(
                    "This storage provider does not support the requested presigned URL options");
        }
        return PresignedUrlDto.builder()
                .url(getPresignedUrl(config, bucketName, objectName))
                .method(options.getMethod())
                .expiresAt(Instant.now().plusSeconds(expirationSeconds))
                .requiredHeaders(Collections.emptyMap())
                .build();
    }
}

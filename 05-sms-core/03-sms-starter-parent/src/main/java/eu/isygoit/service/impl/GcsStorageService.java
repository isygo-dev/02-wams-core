package eu.isygoit.service.impl;

import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.ObjectStoragePageDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.service.IObjectStorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SMS adapter for Google Cloud Storage.
 */
@Service("GCSStorageService")
@Transactional
public class GcsStorageService implements IObjectStorageService {

    private final GcsApiService gcsApiService;

    public GcsStorageService(GcsApiService gcsApiService) {
        this.gcsApiService = gcsApiService;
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
            String objectName = StringUtils.hasText(normalizedPath)
                    ? normalizedPath + "/" + fileName
                    : fileName;
            gcsApiService.upload(config, normalizeBucketName(bucketName), objectName, multipartFile, tags);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS upload failed", e);
        }
    }

    @Override
    public byte[] download(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            return gcsApiService.download(config, normalizeBucketName(bucketName), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS download failed", e);
        }
    }

    @Override
    public InputStream downloadStream(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            return gcsApiService.downloadStream(config, normalizeBucketName(bucketName), fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS download failed", e);
        }
    }

    @Override
    public void deleteFile(StorageConfig config, String bucketName, String fileName) {
        try {
            gcsApiService.deleteFile(config, normalizeBucketName(bucketName), fileName);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS object deletion failed", e);
        }
    }

    @Override
    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags,
                                                IEnumLogicalOperator.Types condition) {
        try {
            return gcsApiService.getObjectByTags(config, normalizeBucketName(bucketName), tags, condition);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS tag search failed", e);
        }
    }

    @Override
    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            gcsApiService.updateTags(config, normalizeBucketName(bucketName), objectName, tags);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS tag update failed", e);
        }
    }

    @Override
    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            return gcsApiService.getObjects(config, normalizeBucketName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("GCS object listing failed", e);
        }
    }

    @Override
    public ObjectStoragePageDto getObjectsPage(StorageConfig config, String bucketName, int pageSize, String cursor) {
        try {
            return gcsApiService.getObjectsPage(
                    config, normalizeBucketName(bucketName), pageSize, cursor);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS object page listing failed", e);
        }
    }

    @Override
    public void deleteObjects(StorageConfig config, String bucketName, List<ObjectDeleteRequestDto> objects) {
        try {
            gcsApiService.deleteObjects(config, normalizeBucketName(bucketName), objects);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS bulk object deletion failed", e);
        }
    }

    @Override
    public void saveBuckets(StorageConfig config, String bucketName) {
        try {
            gcsApiService.makeBucket(config, normalizeBucketName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("GCS bucket creation failed", e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean status) {
        try {
            gcsApiService.setVersioningBucket(config, normalizeBucketName(bucketName), status);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS bucket versioning update failed", e);
        }
    }

    @Override
    public void deletebucket(StorageConfig config, String bucketName) {
        try {
            gcsApiService.deleteBucket(config, normalizeBucketName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("GCS bucket deletion failed", e);
        }
    }

    @Override
    public List<BucketDto> getBuckets(StorageConfig config) {
        try {
            return gcsApiService.getBuckets(config);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS bucket listing failed", e);
        }
    }

    @Override
    public StorageObjectMetadataDto getMetaData(StorageConfig config, String bucketName, String objectName, String versionID) {
        try {
            return gcsApiService.getMetaData(config, normalizeBucketName(bucketName), objectName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS metadata retrieval failed", e);
        }
    }

    @Override
    public String getPresignedUrl(StorageConfig config, String bucketName, String objectName) {
        try {
            return gcsApiService.getPresignedUrl(config, normalizeBucketName(bucketName), objectName);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS signed URL generation failed", e);
        }
    }

    @Override
    public PresignedUrlDto getPresignedUrl(StorageConfig config, String bucketName, String objectName,
                                           PresignedUrlRequestDto options) {
        try {
            return gcsApiService.getPresignedUrl(config, normalizeBucketName(bucketName), objectName, options);
        } catch (Exception e) {
            throw new ObjectStorageException("GCS signed URL generation failed", e);
        }
    }

    private String normalizeBucketName(String bucketName) {
        return bucketName == null ? null : bucketName.toLowerCase(Locale.ROOT);
    }
}

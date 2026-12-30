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
 * SMS adapter for Azure Blob Storage.
 */
@Service("AzureBlobStorageService")
@Transactional
public class AzureBlobStorageService implements IObjectStorageService {

    private final AzureBlobApiService azureBlobApiService;

    public AzureBlobStorageService(AzureBlobApiService azureBlobApiService) {
        this.azureBlobApiService = azureBlobApiService;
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
            azureBlobApiService.upload(config, normalizeContainerName(bucketName), objectName, multipartFile, tags);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob upload failed", e);
        }
    }

    @Override
    public byte[] download(StorageConfig config, String bucketName, String fileName, String versionId) {
        try {
            return azureBlobApiService.download(config, normalizeContainerName(bucketName), fileName, versionId);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob download failed", e);
        }
    }

    @Override
    public InputStream downloadStream(StorageConfig config, String bucketName, String fileName, String versionId) {
        try {
            return azureBlobApiService.downloadStream(
                    config, normalizeContainerName(bucketName), fileName, versionId);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob download failed", e);
        }
    }

    @Override
    public void deleteFile(StorageConfig config, String bucketName, String fileName) {
        try {
            azureBlobApiService.deleteFile(config, normalizeContainerName(bucketName), fileName);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob object deletion failed", e);
        }
    }

    @Override
    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags,
                                                IEnumLogicalOperator.Types condition) {
        try {
            return azureBlobApiService.getObjectByTags(
                    config, normalizeContainerName(bucketName), tags, condition);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob tag search failed", e);
        }
    }

    @Override
    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            azureBlobApiService.updateTags(config, normalizeContainerName(bucketName), objectName, tags);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob tag update failed", e);
        }
    }

    @Override
    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            return azureBlobApiService.getObjects(config, normalizeContainerName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob object listing failed", e);
        }
    }

    @Override
    public ObjectStoragePageDto getObjectsPage(StorageConfig config, String bucketName, int pageSize, String cursor) {
        try {
            return azureBlobApiService.getObjectsPage(
                    config, normalizeContainerName(bucketName), pageSize, cursor);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob object page listing failed", e);
        }
    }

    @Override
    public void deleteObjects(StorageConfig config, String bucketName, List<ObjectDeleteRequestDto> objects) {
        try {
            azureBlobApiService.deleteObjects(config, normalizeContainerName(bucketName), objects);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob bulk deletion failed", e);
        }
    }

    @Override
    public void saveBuckets(StorageConfig config, String bucketName) {
        try {
            azureBlobApiService.makeBucket(config, normalizeContainerName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob container creation failed", e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean enabled) {
        try {
            azureBlobApiService.setVersioningBucket(config, normalizeContainerName(bucketName), enabled);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob versioning configuration failed", e);
        }
    }

    @Override
    public void deletebucket(StorageConfig config, String bucketName) {
        try {
            azureBlobApiService.deleteBucket(config, normalizeContainerName(bucketName));
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob container deletion failed", e);
        }
    }

    @Override
    public List<BucketDto> getBuckets(StorageConfig config) {
        try {
            return azureBlobApiService.getBuckets(config);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob container listing failed", e);
        }
    }

    @Override
    public StorageObjectMetadataDto getMetaData(StorageConfig config, String bucketName, String objectName, String versionId) {
        try {
            return azureBlobApiService.getMetaData(
                    config, normalizeContainerName(bucketName), objectName, versionId);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob metadata retrieval failed", e);
        }
    }

    @Override
    public String getPresignedUrl(StorageConfig config, String bucketName, String objectName) {
        try {
            return azureBlobApiService.getPresignedUrl(config, normalizeContainerName(bucketName), objectName);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob SAS URL generation failed", e);
        }
    }

    @Override
    public PresignedUrlDto getPresignedUrl(StorageConfig config, String bucketName, String objectName,
                                           PresignedUrlRequestDto options) {
        try {
            return azureBlobApiService.getPresignedUrl(
                    config, normalizeContainerName(bucketName), objectName, options);
        } catch (Exception e) {
            throw new ObjectStorageException("Azure Blob SAS URL generation failed", e);
        }
    }

    private String normalizeContainerName(String containerName) {
        return containerName == null ? null : containerName.toLowerCase(Locale.ROOT);
    }
}

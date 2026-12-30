package eu.isygoit.service.impl;

import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.s3.object.MetaData;
import eu.isygoit.service.IObjectStorageService;
import io.minio.messages.DeleteObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * The type Ceph storage service.
 */
@Slf4j
@Service("CephStorageService")
@Transactional
public class CephStorageService implements IObjectStorageService {

    @Autowired
    private CephApiService cephApiService;

    @Override
    public void upload(StorageConfig config, String bucketName, String path, Map<String, String> tags, MultipartFile multipartFile) {
        try {

            String objectName = !StringUtils.hasText(path)
                    ? multipartFile.getOriginalFilename()
                    : path.replaceAll("^/+|/+$", "") + "/" + multipartFile.getOriginalFilename();
            cephApiService.uploadFile(config, bucketName, objectName, multipartFile, tags);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjects(StorageConfig config, String bucketName) {
        try {
            return cephApiService.getObjects(config, bucketName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public byte[] download(StorageConfig config, String bucketName, String fileName, String versionID) {
        try {
            return cephApiService.getObject(config, bucketName, fileName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deleteFile(StorageConfig config, String bucketName, String fileName) {
        try {
            cephApiService.deleteObject(config, bucketName, fileName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void updateTags(StorageConfig config, String bucketName, String objectName, Map<String, String> tags) {
        try {
            cephApiService.updateTags(config, bucketName, objectName, tags);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<FileStorageDto> getObjectByTags(StorageConfig config, String bucketName, Map<String, String> tags, IEnumLogicalOperator.Types condition) {
        try {
            return cephApiService.getObjectByTags(config, bucketName, tags, condition);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deleteObjects(StorageConfig config, String bucketName, List<DeleteObject> objects) {
        try {
            cephApiService.deleteObjects(config, bucketName, objects);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void saveBuckets(StorageConfig config, String bucketName) {
        try {
            cephApiService.setVersioningBucket(config, bucketName, status);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void setVersioningBucket(StorageConfig config, String bucketName, boolean status) {
        try {
            cephApiService.makeBucket(config, bucketName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public void deletebucket(StorageConfig config, String bucketName) {
        try {
            cephApiService.deletebucket(config, bucketName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public List<BucketDto> getBuckets(StorageConfig config) {
        try {
            return cephApiService.getBuckets(config);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public MetaData getMetaData(StorageConfig config, String lowerCase, String objectName, String versionID) {
        try {
            return cephApiService.getMetaData(config, lowerCase, objectName, versionID);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public String getPresignedUrl(StorageConfig config, String lowerCase, String objectName) {
        try {
            return cephApiService.getPresignedObjectUrl(config, lowerCase, objectName);
        } catch (Exception e) {
            throw new ObjectStorageException(e);
        }
    }
}

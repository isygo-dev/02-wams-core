package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.api.ObjectStorageServiceApi;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerExceptionHandler;
import eu.isygoit.dto.data.BucketDto;
import eu.isygoit.dto.data.FileStorageDto;
import eu.isygoit.dto.data.FileTagsDto;
import eu.isygoit.dto.data.MultipartUploadCompletionDto;
import eu.isygoit.dto.data.MultipartUploadDto;
import eu.isygoit.dto.data.MultipartUploadPartRequestDto;
import eu.isygoit.dto.data.MultipartUploadPartUrlDto;
import eu.isygoit.dto.data.ObjectDeleteRequestDto;
import eu.isygoit.dto.data.ObjectStoragePageDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.dto.exception.ObjectStorageException;
import eu.isygoit.enums.IEnumLogicalOperator;
import eu.isygoit.exception.handler.SmsExceptionHandler;
import eu.isygoit.factory.StorageFactoryService;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.service.IStorageConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The type Object storage controller.
 */
@Slf4j
@RestController
@InjectExceptionHandler(SmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/storage")
public class ObjectStorageController extends ControllerExceptionHandler implements ObjectStorageServiceApi {

    @Autowired
    private StorageFactoryService storageFactoryService;

    @Autowired
    private IStorageConfigService storageConfigService;

    @Override
    public ResponseEntity<Object> upload(
            String tenant,
            String bucketName,
            String path,
            String fileName,
            Map<String, String> tags,
            MultipartFile file) {
        try {
            if (!StringUtils.hasText(fileName) || ".".equals(fileName) || "..".equals(fileName)
                    || fileName.contains("/") || fileName.contains("\\")) {
                throw new IllegalArgumentException("A single destination filename is required");
            }
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).upload(config,
                    bucketName.toLowerCase(),
                    path.replace("#", "/").toLowerCase(),
                    fileName,
                    tags,
                    file);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Resource> download(
            String tenant,
            String bucketName,
            String path,
            String fileName,
            String versionID) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            String objectName = path.replace("#", "/").toLowerCase() + "/" + fileName;
            StorageObjectMetadataDto metadata = storageFactoryService.getService(config.getType())
                    .getMetaData(config, bucketName.toLowerCase(), objectName, versionID);
            ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                    .contentLength(metadata.getSize());
            if (metadata.getContentType() != null && !metadata.getContentType().isBlank()) {
                response.contentType(MediaType.parseMediaType(metadata.getContentType()));
            } else {
                response.contentType(MediaType.APPLICATION_OCTET_STREAM);
            }
            InputStream data = storageFactoryService
                    .getService(config.getType())
                    .downloadStream(config, bucketName.toLowerCase(), objectName, versionID);
            return response.body(new InputStreamResource(data) {
                @Override
                public String getFilename() {
                    return fileName;
                }

                @Override
                public long contentLength() {
                    return metadata.getSize();
                }
            });
        } catch (Throwable e) {
            throw new ObjectStorageException(e);
        }
    }

    @Override
    public ResponseEntity<Object> delete(
            String tenant,
            String bucketName,
            String path,
            String fileName) {
        log.info("delete request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType())
                    .deleteFile(config,
                            bucketName.toLowerCase(),
                            path.replace("#", "/").toLowerCase() + "/" + fileName
                    );
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<List<FileStorageDto>> getObjects(
            String tenant, String bucketName) {
        log.info("get objects request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseFactory.responseOk(storageFactoryService.getService(config.getType())
                    .getObjects(config,
                            bucketName.toLowerCase()));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<ObjectStoragePageDto> getObjectsPage(
            String tenant, String bucketName, int pageSize, String cursor) {
        try {
            if (pageSize < 1 || pageSize > 500) {
                throw new IllegalArgumentException("Page size must be between 1 and 500");
            }
            if (cursor != null && cursor.length() > 4096) {
                throw new IllegalArgumentException("Cursor exceeds the maximum supported length");
            }
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseFactory.responseOk(storageFactoryService.getService(config.getType())
                    .getObjectsPage(config, bucketName, pageSize, cursor));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<List<FileStorageDto>> filterObjects(
            String tenant,
            String bucketName,
            List<String> tags,
            IEnumLogicalOperator.Types condition) {
        log.info("getObjectByTags request received");
        try {
            Map<String, String> tagMap = null;
            List<String> tagList = tags;
            if (!CollectionUtils.isEmpty(tagList)) {
                tagMap = tagList.stream().distinct()
                        .collect(Collectors.toMap(s -> s, s -> s));
            }
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            List<FileStorageDto> results = storageFactoryService
                    .getService(config.getType())
                    .getObjectByTags(config,
                            bucketName.toLowerCase(),
                            tagMap,
                            condition);

            return ResponseFactory.responseOk(results);
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> updateTags(
            FileTagsDto fileTags) {
        log.info("updateTags request received");
        try {
            Map<String, String> tagMap = null;
            if (!CollectionUtils.isEmpty(fileTags.getTags())) {
                tagMap = fileTags.getTags();
            }
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(fileTags.getTenant());
            // Combine path and file name into the full object key, same as
            // download/delete/getMetadata — without this, tagging a file that
            // lives under a non-empty path would silently miss (or hit the
            // wrong) object.
            String path = fileTags.getPath() != null ? fileTags.getPath() : "";
            String objectName = path.replace("#", "/").toLowerCase() + "/" + fileTags.getFiletName();
            storageFactoryService.getService(config.getType())
                    .updateTags(config, fileTags.getBucketName().toLowerCase(), objectName, tagMap);

            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> deleteObjects(
            String tenant,
            String bucketName,
            String files) {
        log.info("deleteObjects request received");
        try {
            List<ObjectDeleteRequestDto> objectsMap = new LinkedList<>();
            List<String> objectsList = Arrays.stream(files.split("[,:]")).toList();
            if (!CollectionUtils.isEmpty(objectsList)) {
                objectsList.forEach(d -> {
                    objectsMap.add(new ObjectDeleteRequestDto(d, null));
                });
            }
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).deleteObjects(config,
                    bucketName.toLowerCase(),
                    objectsMap);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> deleteObjectsBatch(
            String tenant,
            String bucketName,
            List<ObjectDeleteRequestDto> objects) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).deleteObjects(
                    config, bucketName.toLowerCase(), objects);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> saveBucket(
            String tenant,
            String bucketName) {
        log.info("getBucketList request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).saveBuckets(config,
                    bucketName.toLowerCase());
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> setVersioningBucket(
            String tenant,
            String bucketName,
            boolean status) {
        log.info("getBucketList request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).setVersioningBucket(config,
                    bucketName.toLowerCase(),
                    status);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<List<BucketDto>> getBuckets(
            String tenant) {
        log.info("getBucketList request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseFactory.responseOk(storageFactoryService.getService(config.getType()).getBuckets(config));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> deleteBucket(
            String tenant,
            String bucketName) {
        log.info("deleteBucket request received");
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType()).deletebucket(config,
                    bucketName.toLowerCase());
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<StorageObjectMetadataDto> getMetadata(
            String tenant,
            String bucketName,
            String path,
            String fileName,
            String versionID) {
        log.info("getMetadata request received for tenant: {}, bucket: {}, path: {}, fileName: {}",
                tenant, bucketName, path, fileName);
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            // Combine path and fileName into the full object name
            String objectName = path.replace("#", "/").toLowerCase() + "/" + fileName;
            StorageObjectMetadataDto metaData = storageFactoryService.getService(config.getType())
                    .getMetaData(config,
                            bucketName.toLowerCase(),
                            objectName,
                            versionID);
            return ResponseEntity.ok(metaData);
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<String> getPresignedUrl(
            String tenant,
            String bucketName,
            String path,
            String fileName) {
        log.info("getPresignedUrl request received for tenant: {}, bucket: {}, path: {}, fileName: {}",
                tenant, bucketName, path, fileName);
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            String objectName = path.replace("#", "/").toLowerCase() + "/" + fileName;
            String url = storageFactoryService.getService(config.getType())
                    .getPresignedUrl(config,
                            bucketName.toLowerCase(),
                            objectName);
            return ResponseEntity.ok(url);
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<PresignedUrlDto> getPresignedUrl(
            String tenant,
            String bucketName,
            String path,
            String fileName,
            PresignedUrlRequestDto options) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            String objectName = path.replace("#", "/").toLowerCase() + "/" + fileName;
            PresignedUrlDto signedUrl = storageFactoryService.getService(config.getType())
                    .getPresignedUrl(config, bucketName.toLowerCase(), objectName, options);
            return ResponseEntity.ok(signedUrl);
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<MultipartUploadDto> initiateMultipartUpload(
            String tenant, String bucketName, String objectName) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseEntity.ok(storageFactoryService.getService(config.getType())
                    .initiateMultipartUpload(config, bucketName.toLowerCase(), objectName));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Boolean> getMultipartUploadCapability(String tenant, String bucketName) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseEntity.ok(storageFactoryService.getService(config.getType())
                    .supportsMultipartUpload(config));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<MultipartUploadPartUrlDto> getMultipartUploadPartUrl(
            String tenant, String bucketName, MultipartUploadPartRequestDto request) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            return ResponseEntity.ok(storageFactoryService.getService(config.getType())
                    .getMultipartUploadPartUrl(config, bucketName.toLowerCase(), request));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> completeMultipartUpload(
            String tenant, String bucketName, MultipartUploadCompletionDto request) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType())
                    .completeMultipartUpload(config, bucketName.toLowerCase(), request);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Object> abortMultipartUpload(
            String tenant, String bucketName, String objectName, String uploadId) {
        try {
            StorageConfig config = storageConfigService.findByTenantIgnoreCase(tenant);
            storageFactoryService.getService(config.getType())
                    .abortMultipartUpload(config, bucketName.toLowerCase(), objectName, uploadId);
            return ResponseFactory.responseOk();
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }
}

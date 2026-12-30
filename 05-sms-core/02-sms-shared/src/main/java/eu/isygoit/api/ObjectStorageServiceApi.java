package eu.isygoit.api;

import eu.isygoit.constants.RestApiConstants;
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
import eu.isygoit.dto.extendable.IdAssignableDto;
import eu.isygoit.enums.IEnumLogicalOperator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;


/**
 * The interface Object storage controller api.
 */
public interface ObjectStorageServiceApi {

    /**
     * Upload response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param path       the path
     * @param fileName   the file name
     * @param tags       the tags
     * @param file       the file
     * @return the response entity
     */
    @Operation(summary = "Upload file Api",
            description = "Upload file")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Object> upload(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName,
            @RequestParam(name = RestApiConstants.TAGS, required = false) Map<String, String> tags,
            @RequestPart(name = RestApiConstants.FILE) MultipartFile file);

    /**
     * Download resource.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param path       the path
     * @param fileName   the file name
     * @param versionID  the version id
     * @return the resource
     */
    @Operation(summary = "Download file Api",
            description = "Download file")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = Resource.class))})
    })
    @GetMapping(path = "/download")
    ResponseEntity<Resource> download(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName,
            @RequestParam(name = RestApiConstants.VERSION_ID, required = false) String versionID);

    /**
     * Delete response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param path       the path
     * @param fileName   the file name
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @DeleteMapping(path = "/delete")
    ResponseEntity<Object> delete(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName);


    /**
     * Gets objects.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @return the objects
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = FileStorageDto.class))})
    })
    @GetMapping(path = "/getObjects")
    ResponseEntity<List<FileStorageDto>> getObjects(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName);

    @Operation(summary = "List objects page",
            description = "Returns a bounded page of current objects and an opaque cursor for the next page.")
    @GetMapping(path = "/getObjects/page")
    ResponseEntity<ObjectStoragePageDto> getObjectsPage(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = "pageSize", defaultValue = "100") int pageSize,
            @RequestParam(name = "cursor", required = false) String cursor);


    /**
     * Filter objects response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param tags       the tags
     * @param condition  the condition
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @GetMapping(path = "/filterObjects")
    ResponseEntity<List<FileStorageDto>> filterObjects(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.TAGS, required = false) List<String> tags,
            @RequestParam(name = RestApiConstants.CONDITION) IEnumLogicalOperator.Types condition);

    /**
     * Update tags response entity.
     *
     * @param fileTags the file tags
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @PutMapping(path = "/updateTags")
    ResponseEntity<Object> updateTags(
            @Valid @RequestBody FileTagsDto fileTags);

    /**
     * Delete objects response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param files      the files
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @DeleteMapping(path = "/deleteObjects")
    ResponseEntity<Object> deleteObjects(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.FILES) String files);

    /**
     * Save bucket response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @PostMapping(path = "/saveBucket")
    ResponseEntity<Object> saveBucket(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName);

    /**
     * Sets versioning bucket.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @param status     the status
     * @return the versioning bucket
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @PostMapping(path = "/setVersioningBucket")
    ResponseEntity<Object> setVersioningBucket(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.STATUS) boolean status);


    /**
     * Gets buckets.
     *
     * @param tenant the tenant
     * @return the buckets
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = BucketDto.class))})
    })
    @GetMapping(path = "/getBuckets")
    ResponseEntity<List<BucketDto>> getBuckets(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant);


    /**
     * Delete bucket response entity.
     *
     * @param tenant     the tenant
     * @param bucketName the bucket name
     * @return the response entity
     */
    @Operation(summary = "xxx Api",
            description = "xxx")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = IdAssignableDto.class))})
    })
    @DeleteMapping(path = "/deleteBucket")
    ResponseEntity<Object> deleteBucket(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName);

    @Operation(summary = "Get object metadata",
            description = "Retrieves metadata (size, content type, ETag, version, tags, etc.) of an object.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Metadata retrieved successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = StorageObjectMetadataDto.class))})
    })
    @GetMapping(path = "/metadata")
    ResponseEntity<StorageObjectMetadataDto> getMetadata(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName,
            @RequestParam(name = RestApiConstants.VERSION_ID, required = false) String versionID);

    @Operation(summary = "Delete objects",
            description = "Deletes objects by complete object key, with an optional version ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Objects deleted successfully")
    })
    @PostMapping(path = "/deleteObjects/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Object> deleteObjectsBatch(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @Valid @RequestBody List<@Valid ObjectDeleteRequestDto> objects);

    @Operation(summary = "Generate pre‑signed URL",
            description = "Returns a time‑limited URL for direct download of an object.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Pre‑signed URL generated",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = String.class))})
    })
    @GetMapping(path = "/presignedUrl")
    ResponseEntity<String> getPresignedUrl(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName);

    @Operation(summary = "Generate a presigned object URL",
            description = "Creates a temporary URL for a supported HTTP method and returns any required request headers.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Presigned URL generated",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = PresignedUrlDto.class))})
    })
    @PostMapping(path = "/presignedUrl", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PresignedUrlDto> getPresignedUrl(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = RestApiConstants.PATH) String path,
            @RequestParam(name = RestApiConstants.FILE_NAME) String fileName,
            @Valid @RequestBody PresignedUrlRequestDto options);

    @Operation(summary = "Initiate multipart upload",
            description = "Creates a multipart upload session on an S3-compatible storage provider.")
    @PostMapping(path = "/multipart/initiate")
    ResponseEntity<MultipartUploadDto> initiateMultipartUpload(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = "objectName") String objectName);

    @Operation(summary = "Check multipart upload support",
            description = "Reports whether the configured storage provider supports multipart uploads.")
    @GetMapping(path = "/multipart/capability")
    ResponseEntity<Boolean> getMultipartUploadCapability(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName);

    @Operation(summary = "Generate multipart part URL",
            description = "Returns a time-limited URL that can upload one part directly to S3-compatible storage. "
                    + "An optional expirationSeconds value is capped by SMS storage policy.")
    @PostMapping(path = "/multipart/part-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<MultipartUploadPartUrlDto> getMultipartUploadPartUrl(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @Valid @RequestBody MultipartUploadPartRequestDto request);

    @Operation(summary = "Complete multipart upload",
            description = "Completes a multipart upload using the part numbers and ETags from the client.")
    @PostMapping(path = "/multipart/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Object> completeMultipartUpload(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @Valid @RequestBody MultipartUploadCompletionDto request);

    @Operation(summary = "Abort multipart upload",
            description = "Aborts an in-progress multipart upload and removes its uploaded parts.")
    @DeleteMapping(path = "/multipart/abort")
    ResponseEntity<Object> abortMultipartUpload(
            @RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
            @RequestParam(name = RestApiConstants.BUCKET_NAME) String bucketName,
            @RequestParam(name = "objectName") String objectName,
            @RequestParam(name = "uploadId") String uploadId);
}
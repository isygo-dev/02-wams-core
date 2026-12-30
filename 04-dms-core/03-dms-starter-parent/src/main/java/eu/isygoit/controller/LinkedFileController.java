package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.api.LinkedFileApi;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerExceptionHandler;
import eu.isygoit.com.rest.service.media.FileDownloadResponses;
import eu.isygoit.constants.RestApiConstants;
import eu.isygoit.dto.common.LinkedFileDownloadUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadCompleteRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadPartUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadSessionDto;
import eu.isygoit.dto.common.LinkedFileRequestDto;
import eu.isygoit.dto.common.LinkedFileResponseDto;
import eu.isygoit.dto.common.PaginatedResponseDto;
import eu.isygoit.exception.handler.DmsExceptionHandler;
import eu.isygoit.mapper.LinkedFileMapper;
import eu.isygoit.model.LinkedFile;
import eu.isygoit.service.ILinkedFileService;
import eu.isygoit.service.RequestContextService;
import eu.isygoit.service.impl.LinkedFileStreamingResource;
import feign.FeignException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * The type Linked file controller.
 */
@Slf4j
@Validated
@RestController
@InjectExceptionHandler(DmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/linked-files")
public class LinkedFileController extends ControllerExceptionHandler implements LinkedFileApi {

    @Autowired
    private ILinkedFileService linkedFileService;
    @Autowired
    private LinkedFileMapper linkedFileMapper;
    @Autowired
    private RequestContextService requestContextService;

    @Override
    public ResponseEntity getBackExceptionResponse(Throwable exception) {
        if (hasCause(exception, FeignException.class)) {
            log.warn("Document storage service is unavailable");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("Document storage service is unavailable");
        }
        return super.getBackExceptionResponse(exception);
    }

    @ExceptionHandler({ConstraintViolationException.class, MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class})
    public ResponseEntity<String> handleInvalidRequest(Exception exception) {
        log.debug("Rejected invalid DMS request: {}", exception.getMessage());
        return ResponseEntity.badRequest().body("Invalid DMS request");
    }

    private boolean hasCause(Throwable exception, Class<? extends Throwable> type) {
        Throwable current = exception;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return false;
    }

    private void logApiException(Throwable exception) {
        if (hasCause(exception, FeignException.class)) {
            log.error("DMS API call failed because a remote dependency is unavailable");
        } else {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, exception);
        }
    }

    @Override
    public ResponseEntity<List<LinkedFileResponseDto>> searchByTags(
            @RequestParam(name = RestApiConstants.TAGS, required = false) List<String> tags) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Search file by tags from tenant: {} / tags:{}", tenant, tags);
        try {
            List<LinkedFileResponseDto> list = linkedFileMapper.listEntityToDto(
                    isUnfiltered(tags) ? linkedFileService.findAll(tenant) : linkedFileService.searchByTags(tenant, tags));
            return ResponseFactory.responseOk(list);
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Boolean> deleteFile(String code) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Delete file by tenant: {} / code: {}", tenant, code);
        try {
            linkedFileService.deleteFile(tenant, code);
            return ResponseFactory.responseOk(true);
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileResponseDto> searchByOriginalName(
            String originalFileName) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Search file by original name from tenant {} : {}", tenant, originalFileName);
        try {
            return ResponseFactory.responseOk(linkedFileMapper.entityToDto(linkedFileService.searchByOriginalFileName(tenant, originalFileName)));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileResponseDto> renameFile(
            String code,
            String newName) {
        return renameFileForTenant(code, newName);
    }

    @Override
    public ResponseEntity<LinkedFileResponseDto> renameFileWithPut(String code, String newName) {
        return renameFileForTenant(code, newName);
    }

    private ResponseEntity<LinkedFileResponseDto> renameFileForTenant(String code, String newName) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("rename file by tenant: {} / code: {} to new name: {}", tenant, code, newName);
        try {
            return ResponseFactory.responseOk(linkedFileMapper.entityToDto(linkedFileService.renameFile(tenant, code, newName)));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<List<LinkedFileResponseDto>> searchByCategories(
            @RequestParam(name = RestApiConstants.CATEGORIES, required = false) List<String> categories) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Search files by categories from tenant {} : {}", tenant, categories);
        try {
            List<LinkedFileResponseDto> list = linkedFileMapper.listEntityToDto(
                    isUnfiltered(categories) ? linkedFileService.findAll(tenant)
                            : linkedFileService.searchByCategories(tenant, categories));
            if (CollectionUtils.isEmpty(list)) {
                return ResponseFactory.responseNoContent();
            }
            return ResponseFactory.responseOk(list);
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> findPage(int page, int size) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            return ResponseFactory.responseOk(toPageResponse(linkedFileService.findAll(tenant, pageable(page, size))));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchByTagsPage(
            List<String> tags, int page, int size) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            Page<LinkedFile> result = isUnfiltered(tags)
                    ? linkedFileService.findAll(tenant, pageable(page, size))
                    : linkedFileService.searchByTags(tenant, tags, PageRequest.of(page, size));
            return ResponseFactory.responseOk(toPageResponse(result));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchByCategoriesPage(
            List<String> categories, int page, int size) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            Page<LinkedFile> result = isUnfiltered(categories)
                    ? linkedFileService.findAll(tenant, pageable(page, size))
                    : linkedFileService.searchByCategories(tenant, categories, pageable(page, size));
            return ResponseFactory.responseOk(toPageResponse(result));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchPage(
            String query, String tags, String category, int page, int size) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        String normalizedQuery = StringUtils.hasText(query) ? query.trim() : null;
        String normalizedTags = StringUtils.hasText(tags) ? tags : null;
        String normalizedCategory = StringUtils.hasText(category) ? category.trim() : null;
        try {
            return ResponseFactory.responseOk(toPageResponse(linkedFileService.searchPage(
                    tenant, normalizedQuery, normalizedTags, normalizedCategory, PageRequest.of(page, size))));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    private PageRequest pageable(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createDate"), Sort.Order.desc("id")));
    }

    private PaginatedResponseDto<LinkedFileResponseDto> toPageResponse(Page<LinkedFile> page) {
        Page<LinkedFileResponseDto> mapped = page.map(linkedFileMapper::entityToDto);
        return PaginatedResponseDto.<LinkedFileResponseDto>builder()
                .content(mapped.getContent())
                .totalElements(mapped.getTotalElements())
                .totalPages(mapped.getTotalPages())
                .pageNumber(mapped.getNumber())
                .pageSize(mapped.getSize())
                .build();
    }

    private boolean isUnfiltered(List<String> values) {
        return CollectionUtils.isEmpty(values) || values.stream().noneMatch(StringUtils::hasText);
    }

    @Override
    public ResponseEntity<LinkedFileResponseDto> upload(
            LinkedFileRequestDto linkedFile) throws IOException {
        // Validate BEFORE touching linkedFile or its file — otherwise the log statement
        // below would throw a NullPointerException on a missing file.
        if (linkedFile == null || linkedFile.getFile() == null) {
            log.warn("Upload rejected: empty request or missing file part");
            return ResponseFactory.responseBadRequest();
        }

        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Uploading file from tenant {} : {}", tenant, linkedFile.getFile().getOriginalFilename());
        try {
            return ResponseFactory.responseOk(LinkedFileResponseDto.builder()
                    .code(linkedFileService.upload(tenant, linkedFile, linkedFile.getFile()))
                    .build());
        } catch (Throwable e) {
            // Use log.error (not log.info) so the stack trace is recorded.
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Resource> download(String code) throws IOException {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        log.info("Downloading file from tenant {} : {}", tenant, code);
        try {
            Resource resource = linkedFileService.download(tenant, code);
            if (resource == null) {
                log.warn("No file found for code {} in tenant {}", code, tenant);
                return ResponseEntity.notFound().build();
            }

            // Remote resources are streams, not local files. "multipart/form-data" is a request format,
            // not a file download response.
            String contentType = null;
            if (resource instanceof LinkedFileStreamingResource) {
                contentType = ((LinkedFileStreamingResource) resource).getContentType();
            }
            if (contentType == null || contentType.isBlank()
                    || "application/octet-stream".equalsIgnoreCase(contentType)) {
                contentType = FileDownloadResponses.resolveContentType(resource, resource.getFilename());
            }

            ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + resource.getFilename() + "\"");
            long contentLength = resource.contentLength();
            if (contentLength >= 0) {
                response.contentLength(contentLength);
            }
            return response.body(resource);
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileDownloadUrlDto> getDownloadUrl(String code) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            Optional<LinkedFileDownloadUrlDto> downloadUrl = linkedFileService.getDownloadUrl(tenant, code);
            return downloadUrl
                    .map(url -> ResponseEntity.ok()
                            .header(HttpHeaders.CACHE_CONTROL, "no-store")
                            .body(url))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                            .header(HttpHeaders.CACHE_CONTROL, "no-store")
                            .build());
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileUploadSessionDto> initializeUpload(LinkedFileUploadRequestDto request) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            return ResponseEntity.ok()
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(linkedFileService.initializeUpload(tenant, request));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileUploadPartUrlDto> getUploadPartUrl(String sessionId, int partNumber) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            return ResponseEntity.ok()
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(linkedFileService.getUploadPartUrl(tenant, sessionId, partNumber));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<LinkedFileResponseDto> completeUpload(
            String sessionId, LinkedFileUploadCompleteRequestDto request) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            return ResponseFactory.responseOk(linkedFileMapper.entityToDto(
                    linkedFileService.completeUpload(tenant, sessionId, request)));
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Void> cancelUpload(String sessionId) {
        String tenant = requestContextService.getCurrentContext().getSenderTenant();
        try {
            linkedFileService.cancelUpload(tenant, sessionId);
            return ResponseEntity.noContent().build();
        } catch (Throwable e) {
            logApiException(e);
            return getBackExceptionResponse(e);
        }
    }
}
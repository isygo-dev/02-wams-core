package eu.isygoit.api;

import eu.isygoit.com.rest.api.ILinkedFileApi;
import eu.isygoit.constants.RestApiConstants;
import eu.isygoit.dto.common.LinkedFileDownloadUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadCompleteRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadPartUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadSessionDto;
import eu.isygoit.dto.common.LinkedFileRequestDto;
import eu.isygoit.dto.common.LinkedFileResponseDto;
import eu.isygoit.dto.common.PaginatedResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;


/**
 * The interface Linked file api.
 */
public interface LinkedFileApi extends ILinkedFileApi<LinkedFileRequestDto> {

    /**
     * Search by tags response entity.
     *
     * @param tags the tags
     * @return the response entity
     */
    @Operation(summary = "searchByTags Api",
            description = "searchByTags")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileResponseDto.class))})
    })
    @GetMapping(path = "/searchByTags")
    ResponseEntity<List<LinkedFileResponseDto>> searchByTags(
            @RequestParam(name = RestApiConstants.TAGS, required = false) List<String> tags);


    /**
     * Search by original name response entity.
     *
     * @param originalFileName the original file name
     * @return the response entity
     */
    @Operation(summary = "Search file by original name Api",
            description = "Search file by original name")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileResponseDto.class))})
    })
    @GetMapping(path = "/searchByOriginalName")
    ResponseEntity<LinkedFileResponseDto> searchByOriginalName(
            @RequestParam(name = RestApiConstants.ORIGINAL_FILE_NAME) String originalFileName);

    /**
     * Rename file response entity.
     *
     * @param code    the code
     * @param newName the new name
     * @return the response entity
     */
    @Deprecated
    @Operation(summary = "Rename file (legacy)",
            description = "Legacy GET mutation. Use PUT /{code}/name instead.",
            deprecated = true)
    @GetMapping(path = "/renameFile")
    ResponseEntity<LinkedFileResponseDto> renameFile(
            @RequestParam(name = RestApiConstants.CODE) String code,
            @RequestParam(name = RestApiConstants.NEW_NAME) String newName);

    @Operation(summary = "Rename file",
            description = "Updates the displayed name of a linked file.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "File renamed",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileResponseDto.class))})
    })
    @PutMapping(path = "/{code}/name")
    ResponseEntity<LinkedFileResponseDto> renameFileWithPut(
            @PathVariable String code,
            @RequestParam(name = RestApiConstants.NEW_NAME) String newName);

    /**
     * Search by categories response entity.
     *
     * @param categories the categories
     * @return the response entity
     */
    @Operation(summary = "Search files by category Api",
            description = "Search files by category")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileResponseDto.class))})
    })
    @GetMapping(path = "/searchByCategories")
    ResponseEntity<List<LinkedFileResponseDto>> searchByCategories(
            @RequestParam(name = RestApiConstants.CATEGORIES, required = false) List<String> categories);

    @Operation(summary = "List linked files by page",
            description = "Returns a tenant-scoped page ordered by creation date descending, then ID descending.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Page of linked files",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = PaginatedResponseDto.class))})
    })
    @GetMapping(path = "/page")
    ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> findPage(
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(100) int size);

    @Operation(summary = "Search linked files by tags with pagination")
    @GetMapping(path = "/page/tags")
    ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchByTagsPage(
            @RequestParam(name = RestApiConstants.TAGS) List<String> tags,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(100) int size);

    @Operation(summary = "Search linked files by categories with pagination")
    @GetMapping(path = "/page/categories")
    ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchByCategoriesPage(
            @RequestParam(name = RestApiConstants.CATEGORIES) List<String> categories,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(100) int size);

    @Operation(summary = "Search linked files with combined filters and pagination",
            description = "Applies optional name/code text, comma-separated tag terms (any match), and category filters "
                    + "together before pagination. Empty filters are ignored; pages are ordered by creation date and ID descending.")
    @GetMapping(path = "/page/search")
    ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> searchPage(
            @RequestParam(name = "query", required = false) @Size(max = 255) String query,
            @RequestParam(name = "tags", required = false) @Size(max = 2048) String tags,
            @RequestParam(name = "category", required = false) @Size(max = 80) String category,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(100) int size);

    @Operation(summary = "Generate a temporary linked-file download URL",
            description = "Returns a short-lived URL for direct download of a remotely stored file.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Temporary download URL generated",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileDownloadUrlDto.class))}),
            @ApiResponse(responseCode = "501", description = "Direct download is disabled or not available for local files")
    })
    @GetMapping(path = "/download-url")
    ResponseEntity<LinkedFileDownloadUrlDto> getDownloadUrl(
            @RequestParam(name = RestApiConstants.CODE) String code);

    @Operation(summary = "Initialize a direct upload",
            description = "Creates a tenant-bound SMS upload session and returns a PUT URL or multipart instructions.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Upload session initialized",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = LinkedFileUploadSessionDto.class))})
    })
    @PostMapping(path = "/upload-sessions")
    ResponseEntity<LinkedFileUploadSessionDto> initializeUpload(
            @Valid @RequestBody LinkedFileUploadRequestDto request);

    @Operation(summary = "Get a multipart upload URL",
            description = "Returns a signed URL for one part of a DMS-owned upload session.")
    @PostMapping(path = "/upload-sessions/{sessionId}/parts/{partNumber}/url")
    ResponseEntity<LinkedFileUploadPartUrlDto> getUploadPartUrl(
            @PathVariable String sessionId,
            @PathVariable int partNumber);

    @Operation(summary = "Finalize a direct upload",
            description = "Verifies the SMS object and publishes its DMS metadata after the upload succeeds.")
    @PostMapping(path = "/upload-sessions/{sessionId}/complete")
    ResponseEntity<LinkedFileResponseDto> completeUpload(
            @PathVariable String sessionId,
            @Valid @RequestBody(required = false) LinkedFileUploadCompleteRequestDto request);

    @Operation(summary = "Cancel a direct upload",
            description = "Aborts an in-progress multipart transfer or removes an uploaded but unpublished object.")
    @DeleteMapping(path = "/upload-sessions/{sessionId}")
    ResponseEntity<Void> cancelUpload(@PathVariable String sessionId);
}

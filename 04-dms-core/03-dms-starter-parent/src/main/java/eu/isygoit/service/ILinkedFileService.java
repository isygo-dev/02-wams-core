package eu.isygoit.service;

import eu.isygoit.com.rest.service.tenancy.ICrudTenantServiceOperations;
import eu.isygoit.dto.common.LinkedFileDownloadUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadCompleteRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadPartUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadSessionDto;
import eu.isygoit.dto.common.LinkedFileRequestDto;
import eu.isygoit.model.LinkedFile;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * The interface Linked file service.
 */
public interface ILinkedFileService extends ICrudTenantServiceOperations<Long, LinkedFile> {
    /**
     * Upload string.
     *
     * @param linkedFile the linked file
     * @param file       the file
     * @return the string
     * @throws IOException the io exception
     */
    String upload(String senderTenant, LinkedFileRequestDto linkedFile, MultipartFile file) throws IOException;

    /**
     * Search by tags list.
     *
     * @param tenant the tenant
     * @param tags   the tags
     * @return the list
     * @throws IOException the io exception
     */
    List<LinkedFile> searchByTags(String tenant, List<String> tags) throws IOException;

    Page<LinkedFile> searchByTags(String tenant, List<String> tags, Pageable pageable);

    /**
     * Delete file.
     *
     * @param tenant the tenant
     * @param code   the code
     * @throws IOException the io exception
     */
    void deleteFile(String tenant, String code) throws IOException;

    /**
     * Search by original name linked file.
     *
     * @param tenant           the tenant
     * @param originalFileName the original name
     * @return the linked file
     * @throws IOException the io exception
     */
    LinkedFile searchByOriginalFileName(String tenant, String originalFileName) throws IOException;

    /**
     * Rename file linked file.
     *
     * @param tenant  the tenant
     * @param code    the old name
     * @param newName the new name
     * @return the linked file
     * @throws IOException the io exception
     */
    LinkedFile renameFile(String tenant, String code, String newName) throws IOException;


    /**
     * Search by categories list.
     *
     * @param tenant     the tenant
     * @param categories the categories
     * @return the list
     * @throws IOException the io exception
     */
    List<LinkedFile> searchByCategories(String tenant, List<String> categories) throws IOException;

    Page<LinkedFile> searchByCategories(String tenant, List<String> categories, Pageable pageable);

    Page<LinkedFile> searchPage(String tenant, String query, String tags, String category, Pageable pageable);

    /**
     * Download resource.
     *
     * @param tenant the tenant
     * @return the resource
     * @throws IOException the io exception
     */
    Resource download(String tenant, String code) throws IOException;

    Optional<LinkedFileDownloadUrlDto> getDownloadUrl(String tenant, String code);

    LinkedFileUploadSessionDto initializeUpload(String tenant, LinkedFileUploadRequestDto request);

    LinkedFileUploadPartUrlDto getUploadPartUrl(String tenant, String sessionId, int partNumber);

    LinkedFile completeUpload(String tenant, String sessionId, LinkedFileUploadCompleteRequestDto request);

    void cancelUpload(String tenant, String sessionId);
}

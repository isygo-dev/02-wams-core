package eu.isygoit.service.impl;

import eu.isygoit.annotation.InjectCodeGen;
import eu.isygoit.annotation.InjectCodeGenKms;
import eu.isygoit.annotation.InjectRepository;
import eu.isygoit.com.rest.service.tenancy.CodeAssignableTenantService;
import eu.isygoit.config.AppProperties;
import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.common.LinkedFileRequestDto;
import eu.isygoit.exception.*;
import eu.isygoit.helper.CRC16Helper;
import eu.isygoit.helper.CRC32Helper;
import eu.isygoit.helper.FileHelper;
import eu.isygoit.model.AppNextCode;
import eu.isygoit.model.Category;
import eu.isygoit.model.LinkedFile;
import eu.isygoit.model.extendable.NextCodeModel;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.remote.kms.KmsIncrementalKeyService;
import eu.isygoit.remote.sms.SmsStorageLinkedFileService;
import eu.isygoit.repository.CategoryRepository;
import eu.isygoit.repository.LinkedFileRepository;
import eu.isygoit.service.ILinkedFileService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * The type Linked file service.
 */
@Slf4j
@Service
@Transactional
@InjectCodeGen(value = NextCodeService.class)
@InjectCodeGenKms(value = KmsIncrementalKeyService.class)
@InjectRepository(value = LinkedFileRepository.class)
public class LinkedFileService extends CodeAssignableTenantService<Long, LinkedFile, LinkedFileRepository> implements ILinkedFileService {

    private static final String STORAGE_BACKEND_LOCAL = "LOCAL";
    private static final String STORAGE_BACKEND_SMS = "SMS";

    private final AppProperties appProperties;
    private final LinkedFileRepository linkedFileRepository;
    private final CategoryRepository categoryRepository;
    private final SmsStorageLinkedFileService smsStorageLinkedFileService;

    public LinkedFileService(AppProperties appProperties,
                             LinkedFileRepository linkedFileRepository,
                             CategoryRepository categoryRepository,
                             SmsStorageLinkedFileService smsStorageLinkedFileService) {
        this.appProperties = appProperties;
        this.linkedFileRepository = linkedFileRepository;
        this.categoryRepository = categoryRepository;
        this.smsStorageLinkedFileService = smsStorageLinkedFileService;
    }

    /**
     * Uploads a file to either local or remote storage, handles deduplication,
     * and saves metadata in the database.
     */
    @Override
    public String upload(String senderTenant, LinkedFileRequestDto dto, MultipartFile file) throws IOException {
        validateSinglePathSegment(senderTenant, "tenant");
        String normalizedPath = normalizeRelativePath(dto.getPath(), false);
        validateFileName(file.getOriginalFilename());

        byte[] content = file.getInputStream().readAllBytes();
        long crc16 = CRC16Helper.calculate(content);
        long crc32 = CRC32Helper.calculate(content);

        // Check for file duplication based on name and CRCs
        List<LinkedFile> existingFiles = linkedFileRepository
                .findByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(senderTenant, dto.getOriginalFileName());

        if (appProperties.getDoNotDuplicate() && !existingFiles.isEmpty()) {
            var lastFile = existingFiles.get(existingFiles.size() - 1); // Java 21 preferred; or get(size - 1)
            if (crc32 == lastFile.getCrc32() && crc16 == lastFile.getCrc16()) {
                throw new FileAlreadyExistsException("Duplicate file: " + file.getOriginalFilename());
            }
        }

        // Resolve category from names (create them if necessary)
        Category category = resolveCategory(dto.getFileCategory());

        // Generate a code if not provided
        if (!StringUtils.hasText(dto.getCode())) {
            dto.setCode(getNextCode());
        }
        validateFileCode(dto.getCode());
        LinkedFile existingByCode = linkedFileRepository.findByCodeIgnoreCase(dto.getCode()).orElse(null);
        if (existingByCode != null && !senderTenant.equalsIgnoreCase(existingByCode.getTenant())) {
            throw new StoreFileException("File code is already assigned to another tenant");
        }

        log.info("{} storage enabled - tenant: {}, file: {}, tags: {}",
                appProperties.getLocalStorageActive() ? "Local" : "Remote",
                senderTenant, file.getOriginalFilename(), dto.getTags());

        // Store file either locally or remotely
        if (appProperties.getLocalStorageActive()) {
            try {
                storeInLocalFileSystem(senderTenant, normalizedPath, dto, file);
            } catch (IOException e) {
                log.error("File local storage failed", e);
                throw new StoreFileException("Unable to loaclly store file: " + file.getOriginalFilename(), e);
            }
        } else {
            storeInRemoteHostedStorageSystem(senderTenant, normalizedPath, dto, file);
        }


        // Build LinkedFile entity
        LinkedFile linkedFile = buildLinkedFile(senderTenant, normalizedPath, dto, file, content.length,
                crc16, crc32, category, existingFiles.size());

        // Update existing record if same code already exists
        if (existingByCode != null) {
            linkedFile.setId(existingByCode.getId());
        }

        linkedFileRepository.save(linkedFile);
        return dto.getCode();
    }

    /**
     * Resolves a list of category names into Category entities (creates if not found).
     */
    private Category resolveCategory(String categoryName) {
        if (!StringUtils.hasText(categoryName)) return null;
        return categoryRepository.findByName(categoryName)
                .orElseGet(() -> categoryRepository.save(Category.builder().name(categoryName).description(categoryName).build()));
    }

    /**
     * Creates a LinkedFile entity with calculated fields and resolved relationships.
     */
    private LinkedFile buildLinkedFile(String senderTenant, String normalizedPath, LinkedFileRequestDto dto,
                                       MultipartFile file, long fileSize,
                                       long crc16, long crc32, Category category, int existingCount) {
        return LinkedFile.builder()
                .code(dto.getCode())
                .originalFileName(file.getOriginalFilename())
                .extension(FilenameUtils.getExtension(file.getOriginalFilename()))
                .tenant(senderTenant)
                .tags(dto.getTags())
                .crc16(crc16)
                .crc32(crc32)
                .size(fileSize)
                .path(normalizedPath)
                .fileCategory(category != null ? category.getName() : null)
                .mimetype(file.getContentType())
                .version(existingCount == 0 ? 1L : existingCount + 1L)
                .storageBackend(appProperties.getLocalStorageActive()
                        ? STORAGE_BACKEND_LOCAL : STORAGE_BACKEND_SMS)
                .storageObjectName(file.getOriginalFilename())
                .build();
    }

    /**
     * Stores the file in a remote file storage system.
     */
    private void storeInRemoteHostedStorageSystem(String senderTenant, String normalizedPath,
                                                  LinkedFileRequestDto dto, MultipartFile file) {
        try {
            ResponseEntity<Object> response = smsStorageLinkedFileService.upload(
                    senderTenant, senderTenant,
                    toSmsPath(normalizedPath),
                    file.getOriginalFilename(),
                    dto.getTags(), file
            );
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new StoreFileException("Remote storage refused file " + file.getOriginalFilename()
                        + " (status " + response.getStatusCode() + ")");
            }
            log.info("Remote upload success: tenant={}, file={}, tags={}",
                    senderTenant, file.getOriginalFilename(), dto.getTags());
        } catch (StoreFileException e) {
            throw e;
        } catch (Exception e) {
            // do not save a file record whose content never reached the storage
            log.error("Remote storage error", e);
            throw new StoreFileException("Unable to store file remotely: " + file.getOriginalFilename(), e);
        }
    }

    /**
     * Stores the file in the local filesystem.
     */
    private void storeInLocalFileSystem(String senderTenant, String normalizedPath,
                                        LinkedFileRequestDto dto, MultipartFile file) throws IOException {
        if (!StringUtils.hasText(appProperties.getUploadDirectory())) {
            log.error("Local storage upload directory is empty for tenant: {}, file: {}", senderTenant, file.getOriginalFilename());
            throw new StoreFileException("Local storage upload directory is empty for tenant: " + senderTenant + ", file: " + file.getOriginalFilename());
        }

        if (!StringUtils.hasText(senderTenant)) {
            log.error("Tenant is empty for file: {}", file.getOriginalFilename());
            throw new StoreFileException("Tenant is empty for file: " + file.getOriginalFilename());
        }

        Path target = resolveLocalDirectory(senderTenant, normalizedPath, true);
        FileHelper.saveMultipartFile(target, dto.getCode(), file,
                FilenameUtils.getExtension(file.getOriginalFilename()),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.SYNC);
    }

    /**
     * Downloads a file (either locally or remotely) using senderTenant and code.
     */
    @Override
    public Resource download(String senderTenant, String code) throws IOException {
        LinkedFile file = linkedFileRepository.findByTenantIgnoreCaseAndCodeIgnoreCase(senderTenant, code)
                .orElseThrow(() -> new LinkedFileNotFoundException("with senderTenant: " + senderTenant + "/code:" + code));

        if (isLocalStorage(file)) {
            return resolveLocalFile(senderTenant, file);
        } else {
            ResponseEntity<Resource> response = smsStorageLinkedFileService.download(

                    file.getTenant(), file.getTenant(),
                    toSmsPath(normalizeRelativePath(file.getPath(), true)),
                    remoteObjectName(file), "");

            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                throw new FileNotFoundException("Remote file not found");
            }
            return response.getBody();
        }
    }

    /**
     * Resolves a local file path and loads it as a Resource.
     */
    private Resource resolveLocalFile(String tenant /*senderTenant*/, LinkedFile file) throws IOException {
        String normalizedPath = normalizeRelativePath(file.getPath(), true);
        Path filePath = resolveLocalDirectory(tenant, normalizedPath, false);
        Path tenantDirectory = resolveTenantDirectory(tenant, false);
        Path fullPath = filePath.resolve(resolveStoredFileName(file)).normalize();
        if (!fullPath.startsWith(tenantDirectory)) {
            throw new ResourceNotFoundException("File path is outside tenant directory for code: " + file.getCode());
        }

        Resource resource = new UrlResource(fullPath.toUri());
        if (!resource.exists()) {
            throw new ResourceNotFoundException("File not found with tenant:" + tenant + "/code:" + file.getCode());
        }
        return resource;
    }

    /**
     * Deletes a file using its tenant and code.
     */
    @Override
    public void deleteFile(String senderTenant, String code) throws IOException {
        LinkedFile file = linkedFileRepository.findByTenantIgnoreCaseAndCodeIgnoreCase(senderTenant, code)
                .orElseThrow(() -> new FileNotFoundException("File not found with tenant:" + senderTenant + " code:" + code));

        if (isLocalStorage(file)) {
            deleteFromLocalFileSystem(file);
        } else {
            deleteFromRemoteHostedStorageSystem(file);
        }

        this.delete(senderTenant, file.getId());
    }

    private void deleteFromRemoteHostedStorageSystem(LinkedFile file) {
        ResponseEntity<Object> response = smsStorageLinkedFileService.delete(
                file.getTenant(),
                file.getTenant(),
                toSmsPath(normalizeRelativePath(file.getPath(), true)),
                remoteObjectName(file));
        if (response == null || !response.getStatusCode().is2xxSuccessful()) {
            throw new StoreFileException("Remote storage refused deletion of file " + file.getOriginalFileName()
                    + (response != null ? " (status " + response.getStatusCode() + ")" : ""));
        }
    }

    private void deleteFromLocalFileSystem(LinkedFile file) throws IOException {
        if (!StringUtils.hasText(appProperties.getUploadDirectory())) {
            throw new StoreFileException("Local storage upload directory is empty for tenant: " + file.getTenant()
                    + ", file: " + file.getOriginalFileName());
        }

        Path tenantDirectory = resolveTenantDirectory(file.getTenant(), false);
        Path fileDirectory = resolveLocalDirectory(file.getTenant(),
                normalizeRelativePath(file.getPath(), true), false);
        Path filePath = fileDirectory.resolve(resolveStoredFileName(file)).normalize();
        if (!filePath.startsWith(tenantDirectory)) {
            throw new StoreFileException("Local storage path is outside tenant directory for file: "
                    + file.getOriginalFileName());
        }
        Files.deleteIfExists(filePath);
    }

    /**
     * Finds the most recent uploaded file with the same original file name.
     */
    @Override
    public LinkedFile searchByOriginalFileName(String senderTenant, String originalFileName) throws IOException {
        return linkedFileRepository.findByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(senderTenant, originalFileName)
                .stream()
                .reduce((first, second) -> second) // Get last (most recent)
                .orElseThrow(() -> new FileNotFoundException("File not found with tenant:" + senderTenant + " originalFileName:" + originalFileName));
    }

    /**
     * Updates the original filename of a stored file.
     */
    @Override
    public LinkedFile renameFile(String senderTenant, String code, String newName) throws IOException {
        LinkedFile file = linkedFileRepository.findByTenantIgnoreCaseAndCodeIgnoreCase(senderTenant, code)
                .orElseThrow(() -> new FileNotFoundException("with tenant:" + senderTenant + "/code:" + code));
        validateFileName(newName);
        if (!StringUtils.hasText(file.getStorageBackend())) {
            file.setStorageBackend(Boolean.TRUE.equals(appProperties.getLocalStorageActive())
                    ? STORAGE_BACKEND_LOCAL : STORAGE_BACKEND_SMS);
        }
        if (!isLocalStorage(file) && !StringUtils.hasText(file.getStorageObjectName())) {
            file.setStorageObjectName(file.getOriginalFileName());
        }
        file.setOriginalFileName(newName);
        return linkedFileRepository.save(file);
    }

    private boolean isLocalStorage(LinkedFile file) {
        if (StringUtils.hasText(file.getStorageBackend())) {
            if (STORAGE_BACKEND_LOCAL.equalsIgnoreCase(file.getStorageBackend())) {
                return true;
            }
            if (STORAGE_BACKEND_SMS.equalsIgnoreCase(file.getStorageBackend())) {
                return false;
            }
            throw new StoreFileException("Unsupported storage backend for file code: " + file.getCode());
        }
        return Boolean.TRUE.equals(appProperties.getLocalStorageActive());
    }

    private String remoteObjectName(LinkedFile file) {
        return StringUtils.hasText(file.getStorageObjectName())
                ? file.getStorageObjectName() : file.getOriginalFileName();
    }

    private String resolveStoredFileName(LinkedFile file) {
        String code = file.getCode();
        validateFileCode(code);
        String extension = file.getExtension();
        if (!StringUtils.hasText(extension)) {
            return code;
        }
        validateFileName(extension);
        return code + "." + extension;
    }

    private Path resolveTenantDirectory(String tenant, boolean createIfMissing) throws IOException {
        if (!StringUtils.hasText(appProperties.getUploadDirectory())) {
            throw new StoreFileException("Local storage upload directory is empty");
        }
        validateSinglePathSegment(tenant, "tenant");

        Path uploadRoot = Path.of(appProperties.getUploadDirectory()).toAbsolutePath().normalize();
        if (createIfMissing) {
            Files.createDirectories(uploadRoot);
        }
        if (!Files.exists(uploadRoot)) {
            return uploadRoot.resolve(tenant).normalize();
        }
        Path realUploadRoot = uploadRoot.toRealPath();
        Path tenantDirectory = realUploadRoot.resolve(tenant).normalize();
        if (!tenantDirectory.startsWith(realUploadRoot)) {
            throw new StoreFileException("Tenant directory is outside the configured upload directory");
        }
        if (createIfMissing) {
            Files.createDirectories(tenantDirectory);
        }
        if (!Files.exists(tenantDirectory)) {
            return tenantDirectory;
        }
        Path realTenantDirectory = tenantDirectory.toRealPath();
        if (!realTenantDirectory.startsWith(realUploadRoot)) {
            throw new StoreFileException("Tenant directory resolves outside the configured upload directory");
        }
        return realTenantDirectory;
    }

    private Path resolveLocalDirectory(String tenant, String normalizedPath, boolean createIfMissing) throws IOException {
        Path tenantDirectory = resolveTenantDirectory(tenant, createIfMissing);
        Path requestedDirectory = StringUtils.hasText(normalizedPath)
                ? tenantDirectory.resolve(normalizedPath).normalize() : tenantDirectory;
        if (!requestedDirectory.startsWith(tenantDirectory)) {
            throw new StoreFileException("Local storage path is outside tenant directory");
        }

        Path current = tenantDirectory;
        if (StringUtils.hasText(normalizedPath)) {
            for (String segment : normalizedPath.split("/")) {
                current = current.resolve(segment);
                if (Files.isSymbolicLink(current)) {
                    throw new StoreFileException("Symbolic links are not allowed in local storage paths");
                }
                if (!Files.exists(current)) {
                    if (!createIfMissing) {
                        return current;
                    }
                    Files.createDirectories(current);
                }
                if (!Files.isDirectory(current)) {
                    throw new StoreFileException("Local storage path contains a non-directory segment");
                }
                Path realCurrent = current.toRealPath();
                if (!realCurrent.startsWith(tenantDirectory)) {
                    throw new StoreFileException("Local storage path resolves outside tenant directory");
                }
                current = realCurrent;
            }
        }
        return current;
    }

    private String normalizeRelativePath(String path, boolean allowEmpty) {
        if (!StringUtils.hasText(path)) {
            if (allowEmpty) {
                return "";
            }
            throw new StoreFileException("Storage path must not be empty");
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")
                || normalized.indexOf('#') >= 0) {
            throw new StoreFileException("Storage path must be relative and cannot contain '#'");
        }
        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new StoreFileException("Storage path contains an invalid segment");
            }
        }
        return String.join("/", segments);
    }

    private String toSmsPath(String normalizedPath) {
        return normalizedPath.replace('/', '#');
    }

    private void validateSinglePathSegment(String value, String name) {
        if (!StringUtils.hasText(value) || value.contains("/") || value.contains("\\")
                || ".".equals(value) || "..".equals(value) || value.matches("^[A-Za-z]:.*")) {
            throw new StoreFileException("Invalid " + name + " path segment");
        }
    }

    private void validateFileCode(String code) {
        validateSinglePathSegment(code, "file code");
    }

    private void validateFileName(String fileName) {
        validateSinglePathSegment(fileName, "file name");
    }

    /**
     * Searches files by matching tags.
     */
    @Override
    public List<LinkedFile> searchByTags(String tenant, List<String> tags) {
        return linkedFileRepository.findByTenantIgnoreCaseAndTagsIn(tenant, tags);
    }

    /**
     * Searches files by matching categories.
     */
    @Override
    public List<LinkedFile> searchByCategories(String tenant, List<String> categories) {
        return linkedFileRepository.findByTenantIgnoreCaseAndFileCategoryIn(tenant, categories);
    }

    /**
     * Initializes the code generation strategy used for file codes.
     */
    @Override
    public NextCodeModel initCodeGenerator() {
        return AppNextCode.builder()
                .tenant(TenantConstants.SUPER_TENANT_NAME)
                .entity(LinkedFile.class.getSimpleName())
                .attribute(SchemaColumnConstantName.C_CODE)
                .prefix("FLE")
                .valueLength(6L)
                .codeValue(1L)
                .increment(1)
                .build();
    }
}
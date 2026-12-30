package eu.isygoit.service.impl;

import eu.isygoit.annotation.InjectCodeGen;
import eu.isygoit.annotation.InjectCodeGenKms;
import eu.isygoit.annotation.InjectRepository;
import eu.isygoit.com.rest.service.tenancy.CodeAssignableTenantService;
import eu.isygoit.config.AppProperties;
import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.common.LinkedFileDownloadUrlDto;
import eu.isygoit.dto.common.LinkedFileRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadCompleteRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadPartUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadSessionDto;
import eu.isygoit.dto.data.MultipartUploadCompletionDto;
import eu.isygoit.dto.data.MultipartUploadDto;
import eu.isygoit.dto.data.MultipartUploadPartRequestDto;
import eu.isygoit.dto.data.MultipartUploadPartUrlDto;
import eu.isygoit.dto.data.PresignedUrlDto;
import eu.isygoit.dto.data.PresignedUrlMethod;
import eu.isygoit.dto.data.PresignedUrlRequestDto;
import eu.isygoit.dto.data.StorageObjectMetadataDto;
import eu.isygoit.exception.*;
import eu.isygoit.helper.CRC16CRC32Helper;
import eu.isygoit.model.AppNextCode;
import eu.isygoit.model.Category;
import eu.isygoit.model.LinkedFile;
import eu.isygoit.model.LinkedFileUploadSession;
import eu.isygoit.model.extendable.NextCodeModel;
import eu.isygoit.model.schema.SchemaColumnConstantName;
import eu.isygoit.model.schema.SchemaConstantSize;
import eu.isygoit.remote.kms.KmsIncrementalKeyService;
import eu.isygoit.remote.sms.SmsStorageLinkedFileService;
import eu.isygoit.remote.sms.SmsStreamingStorageLinkedFileService;
import eu.isygoit.repository.CategoryRepository;
import eu.isygoit.repository.LinkedFileRepository;
import eu.isygoit.repository.LinkedFileUploadSessionRepository;
import eu.isygoit.service.ILinkedFileService;
import feign.Response;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileNotFoundException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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
    private static final String UPLOAD_STATUS_PENDING = "PENDING";
    private static final String UPLOAD_STATUS_COMPLETED = "COMPLETED";
    private static final String UPLOAD_STATUS_CANCELLED = "CANCELLED";
    private static final String UPLOAD_STATUS_EXPIRED = "EXPIRED";
    private static final long MIN_MULTIPART_PART_SIZE_BYTES = 5L * 1024 * 1024;

    private final AppProperties appProperties;
    private final LinkedFileRepository linkedFileRepository;
    private final LinkedFileUploadSessionRepository uploadSessionRepository;
    private final CategoryRepository categoryRepository;
    private final SmsStorageLinkedFileService smsStorageLinkedFileService;
    private final SmsStreamingStorageLinkedFileService smsStreamingStorageLinkedFileService;

    public LinkedFileService(AppProperties appProperties,
                             LinkedFileRepository linkedFileRepository,
                             LinkedFileUploadSessionRepository uploadSessionRepository,
                             CategoryRepository categoryRepository,
                             SmsStorageLinkedFileService smsStorageLinkedFileService,
                             SmsStreamingStorageLinkedFileService smsStreamingStorageLinkedFileService) {
        this.appProperties = appProperties;
        this.linkedFileRepository = linkedFileRepository;
        this.uploadSessionRepository = uploadSessionRepository;
        this.categoryRepository = categoryRepository;
        this.smsStorageLinkedFileService = smsStorageLinkedFileService;
        this.smsStreamingStorageLinkedFileService = smsStreamingStorageLinkedFileService;
    }

    /**
     * Uploads a file to either local or remote storage, handles deduplication,
     * and saves metadata in the database.
     */
    @Override
    public String upload(String senderTenant, LinkedFileRequestDto dto, MultipartFile file) throws IOException {
        if (dto == null || file == null) {
            throw new BadRequestException("Upload metadata and file are required");
        }
        if (file.isEmpty()) {
            throw new BadRequestException("Cannot upload an empty file");
        }
        validateSinglePathSegment(senderTenant, "tenant");
        String normalizedPath = validateUploadMetadata(file.getOriginalFilename(), dto.getPath(),
                file.getContentType(), dto.getFileCategory(), dto.getTags());
        CRC16CRC32Helper.Checksums checksums;
        try (InputStream input = file.getInputStream()) {
            checksums = CRC16CRC32Helper.calculate(input);
        }

        String originalFileName = file.getOriginalFilename();
        long existingCount = linkedFileRepository
                .countByTenantIgnoreCaseAndOriginalFileName(senderTenant, originalFileName);

        if (appProperties.getDoNotDuplicate() && existingCount > 0) {
            LinkedFile latestFile = linkedFileRepository
                    .findFirstByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(senderTenant, originalFileName)
                    .orElseThrow(() -> new IllegalStateException("File count and latest file query are inconsistent"));
            if (checksums.crc32() == latestFile.getCrc32() && checksums.crc16() == latestFile.getCrc16()) {
                throw new FileAlreadyExistsException("Duplicate file: " + originalFileName);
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
        LinkedFile linkedFile = buildLinkedFile(senderTenant, normalizedPath, dto, file, checksums.size(),
                checksums.crc16(), checksums.crc32(), category, existingCount);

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
                                       long crc16, long crc32, Category category, long existingCount) {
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
                throw new DmsStorageUnavailableException("Remote storage refused file " + file.getOriginalFilename()
                        + " (status " + response.getStatusCode() + ")");
            }
            log.info("Remote upload success: tenant={}, file={}, tags={}",
                    senderTenant, file.getOriginalFilename(), dto.getTags());
        } catch (DmsStorageUnavailableException e) {
            throw e;
        } catch (StoreFileException e) {
            throw e;
        } catch (Exception e) {
            // do not save a file record whose content never reached the storage
            log.error("Remote storage error", e);
            throw new DmsStorageUnavailableException("Unable to store file remotely", e);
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
        Path targetFile = target.resolve(dto.getCode() + "." + FilenameUtils.getExtension(file.getOriginalFilename()));
        try (InputStream input = file.getInputStream();
             var output = Files.newOutputStream(targetFile,
                     StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                     StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.SYNC)) {
            input.transferTo(output);
        }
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
            return downloadRemoteResource(
                    file.getTenant(), file.getTenant(),
                    toSmsPath(normalizeRelativePath(file.getPath(), true)),
                    remoteObjectName(file), "", file.getOriginalFileName());
        }
    }

    @Override
    public Optional<LinkedFileDownloadUrlDto> getDownloadUrl(String senderTenant, String code) {
        if (!appProperties.isPresignedUrlEnabled()) {
            return Optional.empty();
        }

        long expirationSeconds = appProperties.getPresignedUrlExpirationSeconds();
        if (expirationSeconds < 1 || expirationSeconds > PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS) {
            throw new IllegalStateException("Configured presigned URL expiration must be between 1 and "
                    + PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS + " seconds");
        }

        LinkedFile file = linkedFileRepository.findByTenantIgnoreCaseAndCodeIgnoreCase(senderTenant, code)
                .orElseThrow(() -> new LinkedFileNotFoundException(
                        "with senderTenant: " + senderTenant + "/code:" + code));
        if (isLocalStorage(file)) {
            return Optional.empty();
        }

        PresignedUrlRequestDto request = new PresignedUrlRequestDto();
        request.setMethod(PresignedUrlMethod.GET);
        request.setExpirationSeconds(expirationSeconds);
        String downloadFileName = StringUtils.hasText(file.getOriginalFileName())
                ? file.getOriginalFileName() : file.getCode();
        request.setResponseContentDisposition(ContentDisposition.attachment()
                .filename(downloadFileName, StandardCharsets.UTF_8)
                .build()
                .toString());
        ResponseEntity<PresignedUrlDto> response = smsStorageLinkedFileService.getPresignedUrl(
                file.getTenant(),
                file.getTenant(),
                toSmsPath(normalizeRelativePath(file.getPath(), true)),
                remoteObjectName(file),
                request);

        if (response == null || !response.getStatusCode().is2xxSuccessful()
                || response.getBody() == null || !StringUtils.hasText(response.getBody().getUrl())) {
            throw new DmsStorageUnavailableException("SMS did not return a valid presigned download URL");
        }

        PresignedUrlDto signedUrl = response.getBody();
        validatePresignedUrl(signedUrl.getUrl());
        return Optional.of(LinkedFileDownloadUrlDto.builder()
                .url(signedUrl.getUrl())
                .expiresAt(signedUrl.getExpiresAt())
                .build());
    }

    @Override
    public LinkedFileUploadSessionDto initializeUpload(String senderTenant, LinkedFileUploadRequestDto request) {
        validateDirectUploadConfiguration();
        if (Boolean.TRUE.equals(appProperties.getLocalStorageActive())) {
            throw new StoreFileException("Direct upload is available only for SMS-backed storage");
        }
        if (request == null) {
            throw new StoreFileException("Upload metadata is required");
        }
        validateSinglePathSegment(senderTenant, "tenant");
        String normalizedPath = validateUploadMetadata(request.getOriginalFileName(), request.getPath(),
                request.getContentType(), request.getFileCategory(), request.getTags());
        long fileSize = request.getSize() == null ? 0 : request.getSize();
        if (fileSize < 1 || fileSize > appProperties.getPresignedUploadMaxFileSizeBytes()) {
            throw new BadRequestException("File size is outside the configured direct-upload limits");
        }
        boolean multipart = fileSize > appProperties.getPresignedUploadMultipartThresholdBytes();
        long partSize = appProperties.getPresignedUploadMultipartPartSizeBytes();
        if (multipart && (fileSize - 1) / partSize + 1 > 10_000) {
            throw new StoreFileException("File requires more than the supported multipart part count");
        }
        if (multipart) {
            ResponseEntity<Boolean> capability = smsStorageLinkedFileService.getMultipartUploadCapability(
                    senderTenant, senderTenant);
            if (capability == null || !capability.getStatusCode().is2xxSuccessful()
                    || !Boolean.TRUE.equals(capability.getBody())) {
                throw new DmsStorageUnavailableException(
                        "Configured SMS storage provider does not support multipart uploads");
            }
        }

        String code = getNextCode();
        validateFileCode(code);
        if (linkedFileRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw new StoreFileException("Generated file code is already in use");
        }
        String extension = FilenameUtils.getExtension(request.getOriginalFileName());
        String storageObjectName = code + (StringUtils.hasText(extension) ? "." + extension : "");
        if (storageObjectName.length() > SchemaConstantSize.FILE_NAME_SIZE) {
            throw new StoreFileException("Generated storage object name exceeds the supported length");
        }

        Instant expiresAt = Instant.now().plusSeconds(appProperties.getPresignedUploadSessionExpirationSeconds());
        LinkedFileUploadSession session = LinkedFileUploadSession.builder()
                .id(UUID.randomUUID().toString())
                .tenant(senderTenant)
                .code(code)
                .originalFileName(request.getOriginalFileName())
                .path(normalizedPath)
                .extension(extension)
                .contentType(request.getContentType())
                .fileCategory(request.getFileCategory())
                .tags(request.getTags())
                .expectedSize(fileSize)
                .storageObjectName(storageObjectName)
                .multipart(multipart)
                .status(UPLOAD_STATUS_PENDING)
                .expiresAt(expiresAt)
                .build();

        if (multipart) {
            ResponseEntity<MultipartUploadDto> response = smsStorageLinkedFileService.initiateMultipartUpload(
                    senderTenant, senderTenant, smsObjectKey(normalizedPath, storageObjectName));
            if (response == null || !response.getStatusCode().is2xxSuccessful()
                    || response.getBody() == null || !StringUtils.hasText(response.getBody().getUploadId())) {
                throw new DmsStorageUnavailableException("SMS did not return a valid multipart upload session");
            }
            session.setMultipartUploadId(response.getBody().getUploadId());
            try {
                uploadSessionRepository.saveAndFlush(session);
            } catch (RuntimeException e) {
                try {
                    smsStorageLinkedFileService.abortMultipartUpload(senderTenant, senderTenant,
                            smsObjectKey(normalizedPath, storageObjectName), session.getMultipartUploadId());
                } catch (RuntimeException cleanupFailure) {
                    e.addSuppressed(cleanupFailure);
                }
                throw e;
            }
            return LinkedFileUploadSessionDto.builder()
                    .sessionId(session.getId())
                    .code(code)
                    .multipart(true)
                    .partSizeBytes(partSize)
                    .expiresAt(expiresAt)
                    .build();
        }

        PresignedUrlRequestDto options = new PresignedUrlRequestDto();
        options.setMethod(PresignedUrlMethod.PUT);
        options.setExpirationSeconds(appProperties.getPresignedUploadExpirationSeconds());
        options.setContentType(request.getContentType());
        ResponseEntity<PresignedUrlDto> response = smsStorageLinkedFileService.getPresignedUrl(
                senderTenant, senderTenant, toSmsPath(normalizedPath), storageObjectName, options);
        if (response == null || !response.getStatusCode().is2xxSuccessful()
                || response.getBody() == null || !StringUtils.hasText(response.getBody().getUrl())) {
            throw new DmsStorageUnavailableException("SMS did not return a valid presigned upload URL");
        }
        PresignedUrlDto signedUrl = response.getBody();
        if (signedUrl.getMethod() != PresignedUrlMethod.PUT) {
            throw new DmsStorageUnavailableException("SMS returned a presigned URL with an unexpected HTTP method");
        }
        validatePresignedUrl(signedUrl.getUrl());
        uploadSessionRepository.saveAndFlush(session);
        return LinkedFileUploadSessionDto.builder()
                .sessionId(session.getId())
                .code(code)
                .multipart(false)
                .url(signedUrl.getUrl())
                .method(signedUrl.getMethod().name())
                .requiredHeaders(signedUrl.getRequiredHeaders())
                .expiresAt(signedUrl.getExpiresAt())
                .build();
    }

    @Override
    public LinkedFileUploadPartUrlDto getUploadPartUrl(String senderTenant, String sessionId, int partNumber) {
        if (!appProperties.isPresignedUploadEnabled()) {
            throw new StoreFileException("Direct upload is disabled");
        }
        LinkedFileUploadSession session = findPendingUploadSession(senderTenant, sessionId);
        if (!session.isMultipart()) {
            throw new StoreFileException("Upload session does not use multipart transfer");
        }
        long partSize = appProperties.getPresignedUploadMultipartPartSizeBytes();
        long partCount = (session.getExpectedSize() - 1) / partSize + 1;
        if (partNumber < 1 || partNumber > partCount) {
            throw new StoreFileException("Multipart part number is outside the expected range");
        }
        Instant now = Instant.now();
        long remainingSessionSeconds = Duration.between(now, session.getExpiresAt()).getSeconds();
        if (remainingSessionSeconds < 1) {
            throw new StoreFileException("Upload session is too close to expiration to issue a part URL");
        }
        long partUrlExpirationSeconds = Math.min(
                appProperties.getPresignedUploadExpirationSeconds(), remainingSessionSeconds);
        MultipartUploadPartRequestDto request = new MultipartUploadPartRequestDto(
                smsObjectKey(session.getPath(), session.getStorageObjectName()),
                session.getMultipartUploadId(), partNumber, partUrlExpirationSeconds);
        ResponseEntity<MultipartUploadPartUrlDto> response = smsStorageLinkedFileService.getMultipartUploadPartUrl(
                senderTenant, senderTenant, request);
        if (response == null || !response.getStatusCode().is2xxSuccessful()
                || response.getBody() == null || !StringUtils.hasText(response.getBody().getUrl())
                || response.getBody().getPartNumber() != partNumber
                || response.getBody().getExpiresAt() == null) {
            throw new DmsStorageUnavailableException("SMS did not return a valid multipart part URL");
        }
        if (!response.getBody().getExpiresAt().isAfter(Instant.now())
                || response.getBody().getExpiresAt().isAfter(session.getExpiresAt())) {
            throw new DmsStorageUnavailableException(
                    "SMS returned a multipart part URL that exceeds the upload session lifetime");
        }
        validatePresignedUrl(response.getBody().getUrl());
        return LinkedFileUploadPartUrlDto.builder()
                .url(response.getBody().getUrl())
                .partNumber(partNumber)
                .expiresAt(response.getBody().getExpiresAt())
                .build();
    }

    @Override
    @Transactional(noRollbackFor = FileAlreadyExistsException.class)
    public LinkedFile completeUpload(String senderTenant, String sessionId,
                                    LinkedFileUploadCompleteRequestDto request) {
        LinkedFileUploadSession session = uploadSessionRepository
                .findForUpdateByIdAndTenant(sessionId, senderTenant)
                .orElseThrow(() -> new LinkedFileNotFoundException("Upload session not found"));
        if (UPLOAD_STATUS_COMPLETED.equals(session.getStatus())) {
            return linkedFileRepository.findByTenantIgnoreCaseAndCodeIgnoreCase(senderTenant, session.getCode())
                    .orElseThrow(() -> new IllegalStateException("Completed upload has no linked-file record"));
        }
        requireActiveSession(session);

        if (session.isMultipart()) {
            List<LinkedFileUploadCompleteRequestDto.Part> parts = request == null ? null : request.getParts();
            validateMultipartParts(session, parts);
            MultipartUploadCompletionDto completion = new MultipartUploadCompletionDto(
                    smsObjectKey(session.getPath(), session.getStorageObjectName()),
                    session.getMultipartUploadId(),
                    parts.stream()
                            .sorted(Comparator.comparingInt(LinkedFileUploadCompleteRequestDto.Part::getPartNumber))
                            .map(part -> new MultipartUploadCompletionDto.Part(part.getPartNumber(), part.getEtag()))
                            .toList());
            try {
                smsStorageLinkedFileService.completeMultipartUpload(senderTenant, senderTenant, completion);
            } catch (RuntimeException completionFailure) {
                try {
                    getUploadedObjectMetadata(session);
                } catch (RuntimeException metadataFailure) {
                    completionFailure.addSuppressed(metadataFailure);
                    throw new DmsStorageUnavailableException("SMS could not complete the multipart upload", completionFailure);
                }
            }
        } else if (request != null && request.getParts() != null && !request.getParts().isEmpty()) {
            throw new StoreFileException("Single-part upload completion must not include multipart parts");
        }

        StorageObjectMetadataDto metadata = getUploadedObjectMetadata(session);
        if (metadata.getSize() != session.getExpectedSize()) {
            throw new StoreFileException("Uploaded object size does not match the initialized upload");
        }
        CRC16CRC32Helper.Checksums checksums = calculateRemoteChecksums(session);
        if (checksums.size() != session.getExpectedSize()) {
            throw new StoreFileException("Uploaded object content size does not match the initialized upload");
        }

        long existingCount = linkedFileRepository
                .countByTenantIgnoreCaseAndOriginalFileName(senderTenant, session.getOriginalFileName());
        if (Boolean.TRUE.equals(appProperties.getDoNotDuplicate()) && existingCount > 0) {
            LinkedFile latestFile = linkedFileRepository
                    .findFirstByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(
                            senderTenant, session.getOriginalFileName())
                    .orElseThrow(() -> new IllegalStateException("File count and latest file query are inconsistent"));
            if (checksums.crc32() == latestFile.getCrc32() && checksums.crc16() == latestFile.getCrc16()) {
                deleteRemoteUploadObject(session);
                session.setStatus(UPLOAD_STATUS_CANCELLED);
                uploadSessionRepository.save(session);
                throw new FileAlreadyExistsException("Duplicate file: " + session.getOriginalFileName());
            }
        }

        Category category = resolveCategory(session.getFileCategory());
        LinkedFile linkedFile = LinkedFile.builder()
                .code(session.getCode())
                .originalFileName(session.getOriginalFileName())
                .extension(session.getExtension())
                .tenant(senderTenant)
                .tags(session.getTags())
                .crc16(checksums.crc16())
                .crc32(checksums.crc32())
                .size(checksums.size())
                .path(session.getPath())
                .fileCategory(category == null ? null : category.getName())
                .mimetype(session.getContentType())
                .version(existingCount + 1)
                .storageBackend(STORAGE_BACKEND_SMS)
                .storageObjectName(session.getStorageObjectName())
                .build();
        linkedFileRepository.save(linkedFile);
        session.setStatus(UPLOAD_STATUS_COMPLETED);
        uploadSessionRepository.save(session);
        return linkedFile;
    }

    @Override
    public void cancelUpload(String senderTenant, String sessionId) {
        LinkedFileUploadSession session = uploadSessionRepository
                .findForUpdateByIdAndTenant(sessionId, senderTenant)
                .orElseThrow(() -> new LinkedFileNotFoundException("Upload session not found"));
        if (UPLOAD_STATUS_CANCELLED.equals(session.getStatus())
                || UPLOAD_STATUS_EXPIRED.equals(session.getStatus())) {
            return;
        }
        if (UPLOAD_STATUS_COMPLETED.equals(session.getStatus())) {
            throw new StoreFileException("A completed upload cannot be cancelled");
        }
        cleanupRemoteUpload(session);
        session.setStatus(UPLOAD_STATUS_CANCELLED);
        uploadSessionRepository.save(session);
    }

    @Scheduled(fixedDelayString = "${app.dms.presigned-upload.cleanup-delay-ms:600000}")
    public void cleanupExpiredUploadSessions() {
        Instant now = Instant.now();
        List<LinkedFileUploadSession> expired =
                uploadSessionRepository.findAllByStatusAndExpiresAtBefore(UPLOAD_STATUS_PENDING, now);
        for (LinkedFileUploadSession session : expired) {
            try {
                cleanupRemoteUpload(session);
                session.setStatus(UPLOAD_STATUS_EXPIRED);
                uploadSessionRepository.save(session);
            } catch (Exception e) {
                log.warn("Failed to clean up expired DMS upload session {}", session.getId(), e);
            }
        }
        List<LinkedFileUploadSession> terminal = uploadSessionRepository.findAllByStatusInAndExpiresAtBefore(
                List.of(UPLOAD_STATUS_CANCELLED, UPLOAD_STATUS_EXPIRED), now);
        for (LinkedFileUploadSession session : terminal) {
            try {
                if (UPLOAD_STATUS_CANCELLED.equals(session.getStatus()) && !session.isMultipart()) {
                    cleanupRemoteUpload(session);
                }
                uploadSessionRepository.delete(session);
            } catch (Exception e) {
                log.warn("Failed to remove terminal DMS upload session {}", session.getId(), e);
            }
        }
        List<LinkedFileUploadSession> completed = uploadSessionRepository
                .findAllByStatusInAndExpiresAtBefore(List.of(UPLOAD_STATUS_COMPLETED), now);
        uploadSessionRepository.deleteAll(completed);
    }

    private void validateDirectUploadConfiguration() {
        if (!appProperties.isPresignedUploadEnabled()) {
            throw new StoreFileException("Direct upload is disabled");
        }
        long expiration = appProperties.getPresignedUploadExpirationSeconds();
        long sessionExpiration = appProperties.getPresignedUploadSessionExpirationSeconds();
        long threshold = appProperties.getPresignedUploadMultipartThresholdBytes();
        long partSize = appProperties.getPresignedUploadMultipartPartSizeBytes();
        long maximumSize = appProperties.getPresignedUploadMaxFileSizeBytes();
        if (expiration < 1 || expiration > PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS
                || sessionExpiration < expiration || sessionExpiration > PresignedUrlRequestDto.MAX_EXPIRATION_SECONDS
                || threshold < 1 || partSize < MIN_MULTIPART_PART_SIZE_BYTES
                || maximumSize < 1 || threshold > maximumSize) {
            throw new IllegalStateException("Direct-upload settings are outside the supported ranges");
        }
    }

    private void validateContentType(String contentType) {
        if (contentType != null && (contentType.length() > SchemaConstantSize.S_UPLOAD_CONTENT_TYPE
                || contentType.chars().anyMatch(character -> character < 0x20 || character == 0x7f))) {
            throw new BadRequestException("Invalid content type");
        }
    }

    private String validateUploadMetadata(String originalFileName, String path,
                                          String contentType, String fileCategory, Map<String, String> tags) {
        validateFileName(originalFileName);
        if (originalFileName.length() > SchemaConstantSize.FILE_NAME_SIZE
                || FilenameUtils.getExtension(originalFileName).length() > SchemaConstantSize.EXTENSION_SIZE) {
            throw new BadRequestException("File name or extension exceeds the supported length");
        }
        String normalizedPath = normalizeRelativePath(path, false);
        if (normalizedPath.length() > SchemaConstantSize.S_UPLOAD_PATH) {
            throw new BadRequestException("Storage path exceeds the supported length");
        }
        if (StringUtils.hasText(fileCategory) && fileCategory.length() > SchemaConstantSize.S_NAME) {
            throw new BadRequestException("File category exceeds the supported length");
        }
        validateContentType(contentType);
        validateTags(tags);
        return normalizedPath;
    }

    private void validateTags(Map<String, String> tags) {
        if (tags == null) {
            return;
        }
        if (tags.size() > SchemaConstantSize.S_UPLOAD_TAG_COUNT) {
            throw new BadRequestException("Upload contains too many tags");
        }
        tags.forEach((key, value) -> {
            if (!StringUtils.hasText(key) || key.length() > SchemaConstantSize.S_UPLOAD_TAG_KEY
                    || value == null || value.length() > SchemaConstantSize.S_UPLOAD_TAG_VALUE) {
                throw new BadRequestException("Upload contains an invalid tag");
            }
        });
    }

    private LinkedFileUploadSession findPendingUploadSession(String senderTenant, String sessionId) {
        LinkedFileUploadSession session = uploadSessionRepository.findByIdAndTenantIgnoreCase(sessionId, senderTenant)
                .orElseThrow(() -> new LinkedFileNotFoundException("Upload session not found"));
        requireActiveSession(session);
        return session;
    }

    private void requireActiveSession(LinkedFileUploadSession session) {
        if (!UPLOAD_STATUS_PENDING.equals(session.getStatus())) {
            throw new StoreFileException("Upload session is no longer active");
        }
        if (!session.getExpiresAt().isAfter(Instant.now())) {
            throw new StoreFileException("Upload session has expired");
        }
    }

    private void validateMultipartParts(LinkedFileUploadSession session,
                                        List<LinkedFileUploadCompleteRequestDto.Part> parts) {
        if (parts == null || parts.isEmpty()) {
            throw new StoreFileException("Multipart completion requires uploaded parts");
        }
        long partSize = appProperties.getPresignedUploadMultipartPartSizeBytes();
        long expectedPartCount = (session.getExpectedSize() - 1) / partSize + 1;
        if (parts.size() != expectedPartCount
                || parts.stream().anyMatch(part -> part == null || !StringUtils.hasText(part.getEtag())
                || part.getEtag().length() > 1024
                || part.getEtag().chars().anyMatch(character -> character < 0x20 || character == 0x7f))
                || parts.stream().map(LinkedFileUploadCompleteRequestDto.Part::getPartNumber).distinct().count()
                != parts.size()
                || parts.stream().anyMatch(part -> part.getPartNumber() < 1
                || part.getPartNumber() > expectedPartCount)) {
            throw new StoreFileException("Multipart completion parts do not match the initialized upload");
        }
    }

    private StorageObjectMetadataDto getUploadedObjectMetadata(LinkedFileUploadSession session) {
        ResponseEntity<StorageObjectMetadataDto> response = smsStorageLinkedFileService.getMetadata(
                session.getTenant(), session.getTenant(), toSmsPath(session.getPath()),
                session.getStorageObjectName(), null);
        if (response == null || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new DmsStorageUnavailableException("SMS did not confirm the uploaded object");
        }
        return response.getBody();
    }

    private CRC16CRC32Helper.Checksums calculateRemoteChecksums(LinkedFileUploadSession session) {
        try (InputStream input = downloadRemoteResource(
                session.getTenant(), session.getTenant(), toSmsPath(session.getPath()),
                session.getStorageObjectName(), null, session.getStorageObjectName()).getInputStream()) {
            return CRC16CRC32Helper.calculate(input);
        } catch (IOException e) {
            throw new StoreFileException("Unable to validate uploaded content from SMS", e);
        }
    }

    private Resource downloadRemoteResource(String tenant, String bucketName, String path,
                                            String objectName, String versionId, String displayFileName)
            throws IOException {
        Response response = smsStreamingStorageLinkedFileService.download(
                tenant, bucketName, path, objectName, versionId);
        if (response == null || response.status() < 200 || response.status() >= 300
                || response.body() == null) {
            if (response != null && response.body() != null) {
                response.body().close();
            }
            throw new FileNotFoundException("Remote file not found");
        }

        long contentLength;
        String contentType = response.headers().entrySet().stream()
                .filter(header -> "content-type".equalsIgnoreCase(header.getKey()))
                .flatMap(header -> header.getValue().stream())
                .findFirst()
                .orElse("application/octet-stream");
        try {
            Optional<String> contentLengthHeader = response.headers().entrySet().stream()
                    .filter(header -> "content-length".equalsIgnoreCase(header.getKey()))
                    .flatMap(header -> header.getValue().stream())
                    .findFirst();
            contentLength = contentLengthHeader.map(Long::parseLong).orElse(-1L);
            if (contentLengthHeader.isPresent() && contentLength < 0) {
                throw new NumberFormatException("Content-Length cannot be negative");
            }
        } catch (NumberFormatException e) {
            response.body().close();
            throw new DmsStorageUnavailableException("SMS returned an invalid Content-Length", e);
        }

        try {
            InputStream input = response.body().asInputStream();
            return new LinkedFileStreamingResource(new FilterInputStream(input) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        response.body().close();
                    }
                }
            }, displayFileName, contentType, contentLength);
        } catch (IOException e) {
            response.body().close();
            throw e;
        }
    }

    private void cleanupRemoteUpload(LinkedFileUploadSession session) {
        if (session.isMultipart() && StringUtils.hasText(session.getMultipartUploadId())) {
            try {
                ResponseEntity<Object> response = smsStorageLinkedFileService.abortMultipartUpload(
                        session.getTenant(), session.getTenant(),
                        smsObjectKey(session.getPath(), session.getStorageObjectName()),
                        session.getMultipartUploadId());
                if (response != null && response.getStatusCode().is2xxSuccessful()) {
                    return;
                }
            } catch (RuntimeException abortFailure) {
                try {
                    deleteRemoteUploadObject(session);
                    return;
                } catch (RuntimeException deleteFailure) {
                    abortFailure.addSuppressed(deleteFailure);
                    throw new DmsStorageUnavailableException("SMS refused multipart upload cleanup", abortFailure);
                }
            }
            deleteRemoteUploadObject(session);
        } else {
            deleteRemoteUploadObject(session);
        }
    }

    private void deleteRemoteUploadObject(LinkedFileUploadSession session) {
        ResponseEntity<Object> response = smsStorageLinkedFileService.delete(
                session.getTenant(), session.getTenant(), toSmsPath(session.getPath()),
                session.getStorageObjectName());
        if (response == null || !response.getStatusCode().is2xxSuccessful()) {
            throw new DmsStorageUnavailableException("SMS refused deletion of the unpublished upload object");
        }
    }

    private String smsObjectKey(String normalizedPath, String fileName) {
        String smsPath = normalizedPath.toLowerCase(java.util.Locale.ROOT);
        return StringUtils.hasText(smsPath) ? smsPath + "/" + fileName : fileName;
    }

    private void validatePresignedUrl(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (!uri.isAbsolute() || !StringUtils.hasText(uri.getHost())
                    || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
                throw new DmsStorageUnavailableException("SMS returned an invalid presigned URL");
            }
        } catch (IllegalArgumentException e) {
            throw new DmsStorageUnavailableException("SMS returned an invalid presigned URL", e);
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
            throw new DmsStorageUnavailableException("Remote storage refused deletion of file " + file.getOriginalFileName()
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
        return linkedFileRepository.findFirstByTenantIgnoreCaseAndOriginalFileNameOrderByCreateDateDesc(senderTenant, originalFileName)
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
            throw new BadRequestException("Storage path must not be empty");
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")
                || normalized.indexOf('#') >= 0) {
            throw new BadRequestException("Storage path must be relative and cannot contain '#'");
        }
        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new BadRequestException("Storage path contains an invalid segment");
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
            throw new BadRequestException("Invalid " + name + " path segment");
        }
    }

    private void validateFileCode(String code) {
        validateSinglePathSegment(code, "file code");
    }

    private void validateFileName(String fileName) {
        if (!StringUtils.hasText(fileName)) {
            throw new BadRequestException("File name is required");
        }
        validateSinglePathSegment(fileName, "file name");
        if (fileName.length() > SchemaConstantSize.FILE_NAME_SIZE) {
            throw new BadRequestException("File name exceeds the supported length");
        }
    }

    /**
     * Searches files by matching tags.
     */
    @Override
    public List<LinkedFile> searchByTags(String tenant, List<String> tags) {
        String normalizedTags = normalizeTagTerms(tags);
        return normalizedTags == null ? findAll(tenant)
                : linkedFileRepository.searchByTagTerms(tenant, normalizedTags);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<LinkedFile> searchByTags(String tenant, List<String> tags, Pageable pageable) {
        String normalizedTags = normalizeTagTerms(tags);
        return normalizedTags == null ? findAll(tenant, pageable)
                : linkedFileRepository.searchPage(tenant, null, normalizedTags, null, pageable);
    }

    private String normalizeTagTerms(List<String> tags) {
        if (tags == null) {
            return null;
        }
        String normalized = tags.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(java.util.stream.Collectors.joining(","));
        return StringUtils.hasText(normalized) ? normalized : null;
    }

    /**
     * Searches files by matching categories.
     */
    @Override
    public List<LinkedFile> searchByCategories(String tenant, List<String> categories) {
        return linkedFileRepository.findByTenantIgnoreCaseAndFileCategoryIn(tenant, categories);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<LinkedFile> searchByCategories(String tenant, List<String> categories, Pageable pageable) {
        return linkedFileRepository.findByTenantIgnoreCaseAndFileCategoryIn(tenant, categories, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<LinkedFile> searchPage(String tenant, String query, String tags, String category, Pageable pageable) {
        return linkedFileRepository.searchPage(tenant, query, tags, category, pageable);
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
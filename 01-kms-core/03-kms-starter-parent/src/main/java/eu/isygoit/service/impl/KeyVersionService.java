package eu.isygoit.service.impl;

import eu.isygoit.dto.KmsDtos.ActiveVersionResponse;
import eu.isygoit.dto.KmsDtos.DisableKeyVersionResponse;
import eu.isygoit.dto.KmsDtos.EnableKeyVersionResponse;
import eu.isygoit.dto.KmsDtos.ListKeyVersionsResponse;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.exception.InvalidKeyStateException;
import eu.isygoit.exception.KeyNotFoundException;
import eu.isygoit.exception.NoActiveVersionException;
import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyVersionRepository;
import eu.isygoit.service.IKeyVersionService;
import eu.isygoit.utils.PaginationUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The type Key version service.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class KeyVersionService implements IKeyVersionService {

    private final KmsKeyVersionRepository kmsKeyVersionRepository;

    @Override
    public DisableKeyVersionResponse disableKeyVersion(String tenant, String keyId, String keyVersionId) {
        log.info("Disabling key: {} for tenant: {}", keyId, tenant);

        KmsKeyVersion keyVersion = kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, keyVersionId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (IEnumKeyStatus.Types.DISABLED.equals(keyVersion.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Key already disabled " + keyId + " v: " + keyVersionId
            );
        }

        // A key must keep at least one usable version
        List<KmsKeyVersion> enabledVersions = kmsKeyVersionRepository
                .findByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(tenant, keyId, IEnumKeyStatus.Types.ENABLED);
        if (enabledVersions.size() == 1 && keyVersionId.equals(enabledVersions.get(0).getVersionId())) {
            throw new InvalidKeyStateException(
                    "Cannot disable the last enabled version of key " + keyId + " v: " + keyVersionId
            );
        }

        keyVersion.setKeyStatus(IEnumKeyStatus.Types.DISABLED);
        keyVersion.setDeactivationDate(java.time.LocalDateTime.now());
        kmsKeyVersionRepository.save(keyVersion);

        return DisableKeyVersionResponse.builder()
                .keyId(keyVersion.getKeyId())
                .keyVersionId(keyVersion.getVersionId())
                .status(keyVersion.getKeyStatus())
                .build();
    }

    @Override
    public EnableKeyVersionResponse enableKeyVersion(String tenant, String keyId, String keyVersionId) {
        log.info("Enabling key: {} for tenant: {}", keyId, tenant);

        KmsKeyVersion keyVersion = kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, keyVersionId)
                .orElseThrow(() -> new KeyNotFoundException(keyId));

        if (IEnumKeyStatus.Types.ENABLED.equals(keyVersion.getKeyStatus())) {
            throw new InvalidKeyStateException(
                    "Key already enabled " + keyId + " v: " + keyVersionId
            );
        }

        keyVersion.setKeyStatus(IEnumKeyStatus.Types.ENABLED);
        keyVersion.setDeactivationDate(null);
        kmsKeyVersionRepository.save(keyVersion);

        return EnableKeyVersionResponse.builder()
                .keyId(keyVersion.getKeyId())
                .keyVersionId(keyVersion.getVersionId())
                .status(keyVersion.getKeyStatus())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ListKeyVersionsResponse listKeyVersions(
            String tenant,
            String keyId,
            Integer limit,
            String nextToken) {

        log.info("Listing key versions for tenant: {} keyId: {}", tenant, keyId);

        int pageSize = (limit != null && limit > 0)
                ? Math.min(limit, 1000)
                : 100;

        int pageNum = PaginationUtils.pageNumber(nextToken);

        Pageable pageable = PageRequest.of(
                pageNum,
                pageSize,
                Sort.by("createDate").descending()
        );

        Page<KmsKeyVersion> page =
                kmsKeyVersionRepository.findByTenantAndKeyId(
                        tenant,
                        keyId,
                        pageable
                );

        List<ListKeyVersionsResponse.KeyVersion> versions =
                page.getContent().stream()
                        .map(v -> ListKeyVersionsResponse.KeyVersion.builder()
                                .keyId(String.valueOf(v.getKeyId()))
                                .versionId(v.getVersionId())
                                .createDate(v.getCreateDate())
                                .status(v.getKeyStatus())
                                .signingAlgorithm(v.getSigningAlgorithm())
                                .expirationModel(v.getExpirationModel())
                                .origin(v.getOrigin())
                                .deactivationDate(v.getDeactivationDate())
                                .validTo(v.getValidTo())
                                .rotationType(v.getRotationType() != null ? v.getRotationType().name() : null)
                                .build()
                        )
                        .toList();

        return ListKeyVersionsResponse.builder()
                .versions(versions)
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ActiveVersionResponse getActiveVersion(String tenant, String keyId) {
        log.info("Getting active version for tenant: {} keyId: {}", tenant, keyId);

        KmsKeyVersion activeVersion = kmsKeyVersionRepository
                .findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(tenant, keyId, IEnumKeyStatus.Types.ENABLED)
                .orElseThrow(() -> new NoActiveVersionException("No active version found for key: " + keyId));

        return ActiveVersionResponse.builder()
                .keyId(activeVersion.getKeyId())
                .versionId(activeVersion.getVersionId())
                .build();
    }
}

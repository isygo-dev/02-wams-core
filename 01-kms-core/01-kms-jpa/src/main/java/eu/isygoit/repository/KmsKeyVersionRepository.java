package eu.isygoit.repository;

import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.enums.IEnumRotationType;
import eu.isygoit.model.KmsKeyVersion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository for KMS Key Version entity
 */
@Repository
public interface KmsKeyVersionRepository extends JpaRepository<KmsKeyVersion, Long> {

    /**
     * List active versions of a key
     */
    Optional<KmsKeyVersion> findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(
            String tenant,
            String keyId,
            IEnumKeyStatus.Types keyStatus
    );

    /**
     * List all versions for a key with pagination
     */
    Page<KmsKeyVersion> findByTenantAndKeyId(String tenant,
                                             String keyId,
                                             Pageable pageable);

    Page<KmsKeyVersion> findByTenantAndKeyIdAndCreateDateIsNotNull(String tenant,
                                                                   String keyId,
                                                                   Pageable pageable);

    /**
     * Oldest version of a key (its initial version).
     */
    Optional<KmsKeyVersion> findFirstByTenantAndKeyIdOrderByCreateDateAsc(String tenant, String keyId);

    /**
     * Versions of a key except one (used to list rotation events without the initial version).
     */
    Page<KmsKeyVersion> findByTenantAndKeyIdAndVersionIdNot(String tenant,
                                                            String keyId,
                                                            String versionId,
                                                            Pageable pageable);

    long countByTenantAndKeyIdAndRotationType(String tenant, String keyId, IEnumRotationType.Types rotationType);

    void deleteByTenantAndKeyId(String tenant,
                                String keyId);

    Optional<KmsKeyVersion> findByTenantAndKeyIdAndVersionId(String tenant,
                                                             String keyId,
                                                             String versionId);

    List<KmsKeyVersion> findByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(String tenant,
                                                                              String keyId,
                                                                              IEnumKeyStatus.Types types);

    @Override
    Optional<KmsKeyVersion> findById(Long id);

    /**
     * Rewrites the key material of one row (the converter protects it with the active master key). Used by the
     * one-shot master key migration.
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update KmsKeyVersion v set v.keyMaterial = :material where v.id = :id")
    int rewriteKeyMaterial(@org.springframework.data.repository.query.Param("id") Long id,
                           @org.springframework.data.repository.query.Param("material") byte[] material);
}

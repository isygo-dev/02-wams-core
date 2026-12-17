package eu.isygoit.repository;

import eu.isygoit.model.KmsKeyGrant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for KMS Key Grant entity
 */
@Repository
public interface KmsKeyGrantRepository extends JpaRepository<KmsKeyGrant, Long> {

    long countByTenant(String tenant);

    long countByTenantAndKeyIdAndRevocationDateIsNull(String tenant, String keyId);

    /**
     * Delete every grant of a key (used when the key is permanently deleted)
     */
    void deleteByTenantAndKeyId(String tenant, String keyId);

    /**
     * Find grant by tenant and grantId
     */
    Optional<KmsKeyGrant> findByTenantAndGrantId(String tenant, String grantId);

    /**
     * Grants of a key that are neither revoked nor retired (expiry is checked by the caller)
     */
    java.util.List<KmsKeyGrant> findByTenantAndKeyIdAndRevocationDateIsNullAndRetirementDateIsNull(String tenant, String keyId);

    /**
     * List grants for a key
     */
    Page<KmsKeyGrant> findByTenantAndKeyId(String tenant, String keyId, Pageable pageable);

    /**
     * List active grants by tenant and principal
     */
    Page<KmsKeyGrant> findByTenantAndRetiringPrincipalAndRevocationDateIsNullAndRetirementDateIsNull(String tenant, String principal, Pageable pageable);

    @Override
    Optional<KmsKeyGrant> findById(Long id);

}

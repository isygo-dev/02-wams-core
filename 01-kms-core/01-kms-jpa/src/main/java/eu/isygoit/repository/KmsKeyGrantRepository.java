package eu.isygoit.repository;

import eu.isygoit.model.KmsKeyGrant;
import org.springframework.cache.annotation.Cacheable;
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

    /**
     * Find grant by tenant and grantId
     */
    @Cacheable(cacheNames = "kmsKeyGrantLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<KmsKeyGrant> findByTenantAndGrantId(String tenant, String grantId);

    /**
     * List grants for a key
     */
    @Cacheable(cacheNames = "kmsKeyGrantLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsKeyGrant> findByTenantAndKeyId(String tenant, String keyId, Pageable pageable);

    /**
     * List active grants by tenant and principal
     */
    @Cacheable(cacheNames = "kmsKeyGrantLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsKeyGrant> findByTenantAndRetiringPrincipalAndRevocationDateIsNullAndRetirementDateIsNull(String tenant, String principal, Pageable pageable);

    @Override
    @Cacheable(cacheNames = "kmsKeyGrantLookup", key = "#p0", unless = "#result == null")
    Optional<KmsKeyGrant> findById(Long id);

}

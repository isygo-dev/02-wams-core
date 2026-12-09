package eu.isygoit.repository;

import eu.isygoit.model.KmsKeyPolicy;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for KMS Key Policy entity
 */
@Repository
public interface KmsKeyPolicyRepository extends JpaRepository<KmsKeyPolicy, Long> {

    /**
     * Find key policy by tenant and keyId
     */
    @Cacheable(cacheNames = "kmsKeyPolicyLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsKeyPolicy> findByTenantAndKeyId(String tenant, String keyId, Pageable pageable);

    @Cacheable(cacheNames = "kmsKeyPolicyLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<KmsKeyPolicy> findByTenantAndKeyId(String tenant, String keyId);

    @Cacheable(cacheNames = "kmsKeyPolicyLookup", key = "{#p0, #p1}", unless = "#result == null")
    long countByTenantAndKeyId(String tenant, String keyId);

    @Override
    @Cacheable(cacheNames = "kmsKeyPolicyLookup", key = "#p0", unless = "#result == null")
    Optional<KmsKeyPolicy> findById(Long id);

}

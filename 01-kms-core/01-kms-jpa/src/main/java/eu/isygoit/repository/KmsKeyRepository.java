package eu.isygoit.repository;

import eu.isygoit.enums.IEnumKeyExpirationModel;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.model.KmsKey;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Repository for KMS Key entity
 */
@Repository
public interface KmsKeyRepository extends JpaRepository<KmsKey, Long> {

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<KmsKey> findByTenantAndKeyId(String tenant, String keyId);

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    List<KmsKey> findByTenantAndKeyStatusAndRotationEnabled(String tenant, IEnumKeyStatus.Types status, boolean rotationEnabled);

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1}", unless = "#result == null")
    Page<KmsKey> findByTenant(String tenant, Pageable pageable);

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    List<KmsKey> findByTenantAndKeyStatusAndDeletionDateBefore(String tenant, IEnumKeyStatus.Types status, LocalDateTime deletionDateBefore);

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    boolean existsByTenantAndPrimaryKeyIdAndRegion(String tenant, String keyId, @NotBlank String replicaRegion);

    @Modifying
    @CacheEvict(cacheNames = "kmsKeyLookup", allEntries = true)
    void deleteByTenantAndKeyId(@Param("tenant") String tenant, @Param("keyId") String keyId);

    @Cacheable(cacheNames = "kmsKeyLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    List<KmsKey> findByTenantAndExpirationModelAndValidToBefore(String tenant, IEnumKeyExpirationModel.Types expirationModel, LocalDateTime validToBefore);

    @Override
    @Cacheable(cacheNames = "kmsKeyLookup", key = "#p0", unless = "#result == null")
    Optional<KmsKey> findById(Long id);
}

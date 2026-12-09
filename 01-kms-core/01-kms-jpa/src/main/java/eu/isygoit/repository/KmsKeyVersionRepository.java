package eu.isygoit.repository;

import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.model.KmsKeyVersion;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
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
    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Optional<KmsKeyVersion> findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(
            String tenant,
            String keyId,
            IEnumKeyStatus.Types keyStatus
    );

    /**
     * List all versions for a key with pagination
     */
    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsKeyVersion> findByTenantAndKeyId(String tenant,
                                             String keyId,
                                             Pageable pageable);

    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsKeyVersion> findByTenantAndKeyIdAndCreateDateIsNotNull(String tenant,
                                                                   String keyId,
                                                                   Pageable pageable);

    @CacheEvict(cacheNames = "kmsKeyVersionLookup", allEntries = true)
    void deleteByTenantAndKeyId(String tenant,
                                String keyId);

    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Optional<KmsKeyVersion> findByTenantAndKeyIdAndVersionId(String tenant,
                                                             String keyId,
                                                             String versionId);

    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    List<KmsKeyVersion> findByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(String tenant,
                                                                              String keyId,
                                                                              IEnumKeyStatus.Types types);

    @Override
    @Cacheable(cacheNames = "kmsKeyVersionLookup", key = "#p0", unless = "#result == null")
    Optional<KmsKeyVersion> findById(Long id);
}

package eu.isygoit.repository;

import eu.isygoit.enums.IEnumCustomKeyStoreStatus;
import eu.isygoit.model.KmsCustomKeyStore;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAssignableRepository;
import jakarta.validation.constraints.NotBlank;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface CustomKeyStoreRepository extends JpaPagingAndSortingTenantAssignableRepository<KmsCustomKeyStore, Long> {

    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "{#p0, #p1}", unless = "#result == null")
    boolean existsByTenantAndName(String tenant, @NotBlank String keyStoreName);

    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "{#p0, #p1, #p2}", unless = "#result == null")
    Page<KmsCustomKeyStore> findByTenantAndIdGreaterThanOrderByIdAsc(String tenant, Long lastId, Pageable pageable);

    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "{#p0, #p1}", unless = "#result == null")
    Page<KmsCustomKeyStore> findByTenantOrderByIdAsc(String tenant, Pageable pageable);

    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "#p0", unless = "#result == null")
    long countByTenant(String tenant);

    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<KmsCustomKeyStore> findByTenantAndId(String tenant, Long keyStoreId);

    @Override
    @Cacheable(cacheNames = "kmsCustomKeyStoreLookup", key = "#p0", unless = "#result == null")
    Optional<KmsCustomKeyStore> findById(Long id);

    List<KmsCustomKeyStore> findByStatus(IEnumCustomKeyStoreStatus.Types status);

}

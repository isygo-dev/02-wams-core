package eu.isygoit.repository;

import eu.isygoit.model.RandomKey;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAssignableRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

import java.util.Optional;

/**
 * The interface Random key repository.
 */
public interface RandomKeyRepository extends JpaPagingAndSortingTenantAssignableRepository<RandomKey, Long> {

    /**
     * Find by tenant ignore case and name optional.
     *
     * @param tenant the tenant
     * @param name   the name
     * @return the optional
     */
    @Cacheable(cacheNames = "randomKeyLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<RandomKey> findByTenantIgnoreCaseAndName(String tenant /*senderTenant*/, String name);

    @CacheEvict(cacheNames = "randomKeyLookup", allEntries = true)
    void deleteByTenantIgnoreCaseAndName(String tenant, String keyName);

    @Override
    @Cacheable(cacheNames = "randomKeyLookup", key = "#p0", unless = "#result == null")
    Optional<RandomKey> findById(Long id);

}

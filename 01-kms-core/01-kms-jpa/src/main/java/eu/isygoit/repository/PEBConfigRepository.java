package eu.isygoit.repository;

import eu.isygoit.model.PEBConfig;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.cache.annotation.Cacheable;

import java.util.Optional;

/**
 * The interface Peb config repository.
 */
public interface PEBConfigRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<PEBConfig, Long> {

    @Override
    @Cacheable(cacheNames = "pebConfigLookup", key = "#p0", unless = "#result == null")
    Optional<PEBConfig> findById(Long id);

}

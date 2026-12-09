package eu.isygoit.repository;

import eu.isygoit.enums.IEnumAuth;
import eu.isygoit.model.PasswordConfig;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.cache.annotation.Cacheable;

import java.util.Optional;

/**
 * The interface Password config repository.
 */
public interface PasswordConfigRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<PasswordConfig, Long> {

    /**
     * Find by tenant ignore case and type optional.
     *
     * @param tenant the tenant
     * @param type   the type
     * @return the optional
     */
    @Cacheable(cacheNames = "passwordConfigLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<PasswordConfig> findByTenantIgnoreCaseAndType(String tenant /*senderTenant*/, IEnumAuth.Types type);

    @Override
    @Cacheable(cacheNames = "passwordConfigLookup", key = "#p0", unless = "#result == null")
    Optional<PasswordConfig> findById(Long id);

}

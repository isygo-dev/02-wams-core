package eu.isygoit.repository;

import eu.isygoit.model.Account;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.cache.annotation.Cacheable;

import java.util.Optional;

/**
 * The interface Account repository.
 */
public interface AccountRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<Account, Long> {

    @Override
    @Cacheable(cacheNames = "accountLookup", key = "#p0", unless = "#result == null")
    Optional<Account> findById(Long id);
}

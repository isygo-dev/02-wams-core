package eu.isygoit.repository;

import eu.isygoit.enums.IEnumToken;
import eu.isygoit.model.TokenConfig;
import eu.isygoit.repository.tenancy.JpaPagingAndSortingTenantAndCodeAssignableRepository;
import org.springframework.cache.annotation.Cacheable;

import java.util.Optional;

/**
 * The interface Token config repository.
 */
public interface TokenConfigRepository extends JpaPagingAndSortingTenantAndCodeAssignableRepository<TokenConfig, Long> {

    /**
     * Find by tenant ignore case and token type optional.
     *
     * @param tenant    the tenant
     * @param tokenType the token type
     * @return the optional
     */
    @Cacheable(cacheNames = "tokenConfigLookup", key = "{#p0, #p1}", unless = "#result == null")
    Optional<TokenConfig> findByTenantIgnoreCaseAndTokenType(String tenant /*senderTenant*/, IEnumToken.Types tokenType);

    /**
     * Whether a token configuration of the tenant is signed with the given KMS key
     */
    boolean existsByTenantIgnoreCaseAndKmsKeyId(String tenant, String kmsKeyId);

    @Override
    @Cacheable(cacheNames = "tokenConfigLookup", key = "#p0", unless = "#result == null")
    Optional<TokenConfig> findById(Long id);
}

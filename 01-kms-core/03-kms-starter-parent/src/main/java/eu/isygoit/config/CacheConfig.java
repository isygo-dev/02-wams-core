package eu.isygoit.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

@Configuration
public class CacheConfig {

    @Bean
    public CacheManager cacheManager(AppProperties appProperties) {
        Long expiryMinutes = appProperties.getKmsCacheExpiryMinutes();
        Long maximumSize = appProperties.getKmsCacheMaximumSize();
        validateCacheSettings(expiryMinutes, maximumSize);
        CaffeineCacheManager cacheManager = new CaffeineCacheManager();
        cacheManager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(expiryMinutes, TimeUnit.MINUTES)
                .maximumSize(maximumSize));
        registerCache(cacheManager, "accessTokenLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "accessTokenLookupWithApplication", expiryMinutes, maximumSize);
        registerCache(cacheManager, "accountLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsKeyLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsAliasLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsCustomKeyStoreLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsKeyGrantLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsKeyPolicyLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsKeyVersionLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "kmsTagLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "passwordConfigLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "passwordInfoLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "pebConfigLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "randomKeyLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "tenantLookup", expiryMinutes, maximumSize);
        registerCache(cacheManager, "tokenConfigLookup", expiryMinutes, maximumSize);
        return cacheManager;
    }

    private void registerCache(CaffeineCacheManager cacheManager, String cacheName, Long expiryMinutes, Long maximumSize) {
        cacheManager.registerCustomCache(cacheName, Caffeine.newBuilder()
                .expireAfterWrite(expiryMinutes, TimeUnit.MINUTES)
                .maximumSize(maximumSize)
                .build());
    }

    private void validateCacheSettings(Long expiryMinutes, Long maximumSize) {
        if (expiryMinutes == null || expiryMinutes < 1) {
            throw new IllegalArgumentException("app.kms.cache.expiry-minutes must be greater than zero");
        }
        if (maximumSize == null || maximumSize < 1) {
            throw new IllegalArgumentException("app.kms.cache.maximum-size must be greater than zero");
        }
    }
}

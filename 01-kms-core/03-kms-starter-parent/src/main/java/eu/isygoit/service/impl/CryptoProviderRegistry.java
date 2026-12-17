package eu.isygoit.service.impl;

import eu.isygoit.service.CryptoProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * The extra crypto providers registered as beans (none by default: everything is done by the software provider).
 */
@Component
public class CryptoProviderRegistry {

    @Autowired(required = false)
    private List<CryptoProvider> providers;

    /**
     * Provider bound to the custom key store, if any.
     */
    public Optional<CryptoProvider> forKeyStore(Long keyStoreId) {
        if (keyStoreId == null || providers == null) {
            return Optional.empty();
        }
        return providers.stream().filter(p -> p.supportsKeyStore(keyStoreId)).findFirst();
    }
}

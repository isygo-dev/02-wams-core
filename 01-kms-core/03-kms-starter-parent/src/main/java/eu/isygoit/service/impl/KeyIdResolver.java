package eu.isygoit.service.impl;

import eu.isygoit.exception.KeyAliasNotFoundException;
import eu.isygoit.exception.KeyNotFoundException;
import eu.isygoit.exception.NullIdentifierException;
import eu.isygoit.model.KmsAlias;
import eu.isygoit.repository.KmsAliasRepository;

/**
 * Resolves what a caller gives as key identifier (US-KMS-031, US-KMS-040): key id, key WRN
 * (wrn:wams:kms:&lt;region&gt;:&lt;account&gt;:key/&lt;id&gt;), alias name (alias/&lt;name&gt;), alias WRN or the legacy alias:&lt;name&gt; form.
 * A WRN of another tenant is never resolved.
 */
public class KeyIdResolver {

    private final KmsAliasRepository aliasRepository;

    public KeyIdResolver(KmsAliasRepository aliasRepository) {
        this.aliasRepository = aliasRepository;
    }

    public String resolve(String tenant, String keyIdOrAlias) {
        if (keyIdOrAlias == null || keyIdOrAlias.isBlank())
            throw new NullIdentifierException("KeyId required");
        if (keyIdOrAlias.startsWith("wrn:")) {
            // wrn:wams:kms:<region>:<account>:<key|alias>/<id>
            String[] parts = keyIdOrAlias.split(":", 6);
            String resource = parts[parts.length - 1];
            if (parts.length == 6) {
                String account = parts[4];
                if (!account.isBlank() && tenant != null && !account.equals(tenant)) {
                    // A WRN of another tenant is never resolved
                    throw new KeyNotFoundException("Key not found: " + keyIdOrAlias);
                }
            }
            if (resource.startsWith("alias/")) {
                return resolveAlias(tenant, resource, keyIdOrAlias);
            }
            return resource.startsWith("key/") ? resource.substring("key/".length()) : resource;
        }
        if (keyIdOrAlias.startsWith("alias/")) {
            return resolveAlias(tenant, keyIdOrAlias, keyIdOrAlias);
        }
        if (keyIdOrAlias.startsWith("alias:")) {
            // Legacy form, still accepted
            String aliasName = keyIdOrAlias.substring("alias:".length());
            return aliasRepository.findByTenantAndAliasName(tenant, aliasName)
                    .map(KmsAlias::getTargetKeyId)
                    .orElseThrow(() -> new KeyAliasNotFoundException("Alias not found: " + keyIdOrAlias));
        }
        return keyIdOrAlias;
    }

    /**
     * Resolves an alias.../<name> (alias name as stored, or the legacy name without the alias/ prefix).
     */
    private String resolveAlias(String tenant, String aliasName, String original) {
        return aliasRepository.findByTenantAndAliasName(tenant, aliasName)
                .or(() -> aliasRepository.findByTenantAndAliasName(tenant, aliasName.substring("alias/".length())))
                .map(KmsAlias::getTargetKeyId)
                .orElseThrow(() -> new KeyAliasNotFoundException("Alias not found: " + original));
    }
}

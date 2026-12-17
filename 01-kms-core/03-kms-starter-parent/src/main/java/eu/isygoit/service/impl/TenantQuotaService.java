package eu.isygoit.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;

/**
 * Per-tenant overrides of the quotas (US-KMS-050): app.kms.quota.tenants.&lt;tenant&gt;.&lt;max-keys|max-aliases|
 * max-grants-per-key|requests-per-second|crypto-requests-per-second&gt;. A tenant without override uses the global value.
 */
@Service
public class TenantQuotaService {

    @Autowired
    private Environment environment;

    private volatile Map<String, Map<String, Integer>> overrides;

    private Map<String, Map<String, Integer>> overrides() {
        Map<String, Map<String, Integer>> current = overrides;
        if (current == null) {
            ResolvableType type = ResolvableType.forClassWithGenerics(Map.class,
                    ResolvableType.forClass(String.class),
                    ResolvableType.forClassWithGenerics(Map.class, String.class, Integer.class));
            current = Binder.get(environment)
                    .bind("app.kms.quota.tenants", Bindable.<Map<String, Map<String, Integer>>>of(type))
                    .orElse(Map.of());
            overrides = current;
        }
        return current;
    }

    /**
     * @param tenant       the tenant
     * @param name         quota name (for example max-keys)
     * @param globalValue  value used when the tenant has no override
     */
    public int limit(String tenant, String name, int globalValue) {
        if (tenant == null) {
            return globalValue;
        }
        Map<String, Integer> tenantValues = overrides().get(tenant.toLowerCase(Locale.ROOT));
        if (tenantValues == null) {
            tenantValues = overrides().get(tenant);
        }
        Integer value = tenantValues == null ? null : tenantValues.get(name);
        return value != null ? value : globalValue;
    }
}

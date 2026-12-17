package eu.isygoit.config;

import eu.isygoit.model.converter.KeyMaterialProtector;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Logs at startup the effective KMS settings and, for each setting that is permissive or legacy, what it means and
 * which property to change (one WARN line per point), so that a developer or operator sees misconfigurations
 * immediately.
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class KmsStartupDiagnostics implements ApplicationRunner {

    @Autowired
    private Environment env;

    @Override
    public void run(ApplicationArguments args) {
        String authz = env.getProperty("app.kms.authz.mode", "permissive");
        boolean envelopeV2 = flag("app.kms.crypto.envelope-v2", false);
        log.info("KMS settings: masterKey={}, authz.mode={}, envelope-v2={}, error-body={}, usage-counters={}, "
                        + "multi-region={}, custom-key-store-simulation={}, legacy-column-write={}",
                KeyMaterialProtector.isConfigured() ? "configured" : "NOT configured", authz, envelopeV2,
                flag("app.kms.error-body.enabled", false), flag("app.kms.usage-counters.enabled", false),
                flag("app.kms.multi-region.enabled", true), flag("app.kms.custom-key-store.simulation.enabled", true),
                flag("app.kms.key-material.legacy-column-write", true));

        if (!KeyMaterialProtector.isConfigured()) {
            warn("key material is stored WITHOUT encryption at rest",
                    "anyone with database access can read every key",
                    "app.kms.master-key.keys.<id> (Base64, 256 bits) and app.kms.master-key.active-id");
        }
        if ("off".equalsIgnoreCase(authz)) {
            warn("authorization is OFF", "no key policy or grant is checked", "app.kms.authz.mode=enforce");
        } else if ("permissive".equalsIgnoreCase(authz)) {
            warn("authorization is observe-only", "denied calls are only audited as WOULD_DENY, never blocked",
                    "app.kms.authz.mode=enforce once the WOULD_DENY audit rows are clean");
        }
        if (!flag("app.security.fail-fast", false)) {
            warn("weak secrets do not stop the startup", "a default HMAC bypass key or a short JWT secret would only be reported",
                    "app.security.fail-fast=true");
        }
        if (flag("app.kms.access.trust-client-claims", true) && !flag("app.kms.access.require-trusted-caller", false)) {
            warn("/access trusts the isAdmin/authorities sent by any caller", "the endpoint is public",
                    "app.kms.access.require-trusted-caller=true (callers must send X-API-KEY)");
        }
        if (flag("app.kms.custom-key-store.simulation.enabled", true)) {
            warn("custom key stores are simulated in memory", "no real HSM or external key manager is used",
                    "app.kms.custom-key-store.simulation.enabled=false outside dev/demo");
        }
        if (!flag("app.kms.deletion.enforce-waiting-period", false)) {
            warn("a key pending deletion can be deleted immediately", "the waiting period is not enforced",
                    "app.kms.deletion.enforce-waiting-period=true");
        }
        if (flag("app.kms.crypto.allow-rsa-pkcs1", false)) {
            warn("RSAES-PKCS1-v1_5 is allowed for new encryptions", "it is vulnerable to padding-oracle attacks",
                    "app.kms.crypto.allow-rsa-pkcs1=false");
        }
        if (!envelopeV2) {
            log.info("KMS config: ciphertexts use the legacy envelope (v1); set app.kms.crypto.envelope-v2=true once every node is upgraded "
                    + "to bind key id/version to the authenticated data");
        }
    }

    private boolean flag(String property, boolean defaultValue) {
        return env.getProperty(property, Boolean.class, defaultValue);
    }

    private void warn(String what, String why, String fix) {
        log.warn("KMS config: {} - {}. Fix: {}", what, why, fix);
    }
}

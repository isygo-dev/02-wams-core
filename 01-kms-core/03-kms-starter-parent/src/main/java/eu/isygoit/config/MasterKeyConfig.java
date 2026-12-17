package eu.isygoit.config;

import eu.isygoit.model.converter.KeyMaterialProtector;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.KmsKeyVersionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Master key for the encryption at rest of the key material (US-KMS-007).
 * <ul>
 *   <li>{@code app.kms.master-key.keys.<id>}: Base64 256-bit master keys (several ids allow a master key rotation);</li>
 *   <li>{@code app.kms.master-key.active-id}: id used for new writes;</li>
 *   <li>{@code app.kms.master-key.required}: refuse to start without a master key (default false);</li>
 *   <li>{@code app.kms.master-key.migrate-on-startup}: one-shot rewrite of every stored secret with the active
 *       master key (default false; set it once, then unset it).</li>
 * </ul>
 * Without any master key the application behaves as before (secrets stored in clear) and logs a warning.
 */
@Slf4j
@Component
public class MasterKeyConfig implements InitializingBean, ApplicationRunner {

    private static final int PAGE_SIZE = 200;

    @Autowired
    private Environment environment;

    @Autowired
    private KmsKeyRepository kmsKeyRepository;

    @Autowired
    private KmsKeyVersionRepository kmsKeyVersionRepository;

    @Value("${app.kms.master-key.active-id:}")
    private String activeId;

    @Value("${app.kms.master-key.required:false}")
    private boolean required;

    @Value("${app.kms.master-key.migrate-on-startup:false}")
    private boolean migrateOnStartup;

    @Override
    public void afterPropertiesSet() {
        Map<String, String> encoded = Binder.get(environment)
                .bind("app.kms.master-key.keys", Bindable.mapOf(String.class, String.class))
                .orElse(Map.of());
        if (encoded.isEmpty()) {
            if (required) {
                throw new IllegalStateException("No master key configured (app.kms.master-key.keys.<id>) while app.kms.master-key.required=true");
            }
            log.warn("KMS key material is stored WITHOUT encryption at rest: configure app.kms.master-key.keys.<id> and app.kms.master-key.active-id");
            return;
        }
        if (!StringUtils.hasText(activeId)) {
            throw new IllegalStateException("app.kms.master-key.active-id must name one of the configured master keys");
        }
        Map<String, byte[]> keys = new HashMap<>();
        encoded.forEach((id, value) -> {
            try {
                keys.put(id, Base64.getDecoder().decode(value.trim()));
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("Master key '" + id + "' is not valid Base64", e);
            }
        });
        KeyMaterialProtector.configure(activeId, keys);
        log.info("KMS key material encryption at rest enabled (active master key id: {})", activeId);
    }

    /**
     * Fails fast when the master key does not match the stored data, then runs the optional migration.
     */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!KeyMaterialProtector.isConfigured()) {
            return;
        }
        try {
            // Reading one row of each table decrypts it: a wrong master key fails here, at startup
            kmsKeyVersionRepository.findAll(PageRequest.of(0, 1));
            kmsKeyRepository.findAll(PageRequest.of(0, 1));
        } catch (RuntimeException e) {
            throw new IllegalStateException("The configured master key does not match the stored key material", e);
        }
        if (migrateOnStartup) {
            migrate();
        }
    }

    private void migrate() {
        long versions = 0;
        for (int page = 0; ; page++) {
            Page<KmsKeyVersion> batch = kmsKeyVersionRepository.findAll(PageRequest.of(page, PAGE_SIZE));
            for (KmsKeyVersion v : batch.getContent()) {
                if (v.getKeyMaterial() != null) {
                    kmsKeyVersionRepository.rewriteKeyMaterial(v.getId(), v.getKeyMaterial());
                    versions++;
                }
            }
            if (!batch.hasNext()) {
                break;
            }
        }
        long keys = 0;
        for (int page = 0; ; page++) {
            Page<KmsKey> batch = kmsKeyRepository.findAll(PageRequest.of(page, PAGE_SIZE));
            for (KmsKey k : batch.getContent()) {
                kmsKeyRepository.rewriteSecrets(k.getId(), k.getKeyMaterial(), k.getImportToken(), k.getPrivateWrappingKey());
                keys++;
            }
            if (!batch.hasNext()) {
                break;
            }
        }
        log.info("Master key migration completed: {} key versions and {} keys rewritten with master key '{}'", versions, keys, activeId);
    }
}

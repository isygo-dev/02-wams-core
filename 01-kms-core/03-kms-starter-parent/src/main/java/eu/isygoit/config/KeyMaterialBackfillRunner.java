package eu.isygoit.config;

import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.mapper.AlgorithmMapper;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.KmsKeyVersionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * One-shot backfill (US-KMS-032): creates the missing key version row of the keys that only hold their material on the
 * key row (legacy keys), so that the material of reference is always the version. Idempotent; enabled with
 * app.kms.key-material.backfill-on-startup=true (default false). Run it before setting
 * app.kms.key-material.legacy-column-write=false.
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class KeyMaterialBackfillRunner implements ApplicationRunner {

    private static final int PAGE_SIZE = 200;

    @Value("${app.kms.key-material.backfill-on-startup:false}")
    private boolean enabled = false;

    @Autowired
    private KmsKeyRepository kmsKeyRepository;

    @Autowired
    private KmsKeyVersionRepository kmsKeyVersionRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        long created = 0;
        for (int page = 0; ; page++) {
            Page<KmsKey> batch = kmsKeyRepository.findAll(PageRequest.of(page, PAGE_SIZE));
            for (KmsKey key : batch.getContent()) {
                if (key.getKeyMaterial() == null && key.getPublicKey() == null) {
                    continue; // nothing to copy (pending import...)
                }
                String versionId = key.getCurrentVersionId();
                if (versionId != null && kmsKeyVersionRepository
                        .findByTenantAndKeyIdAndVersionId(key.getTenant(), key.getKeyId(), versionId).isPresent()) {
                    continue;
                }
                if (versionId == null) {
                    versionId = "v-" + UUID.randomUUID();
                    key.setCurrentVersionId(versionId);
                    kmsKeyRepository.save(key);
                }
                kmsKeyVersionRepository.save(KmsKeyVersion.builder()
                        .tenant(key.getTenant())
                        .keyId(key.getKeyId())
                        .versionId(versionId)
                        .keyStatus(IEnumKeyStatus.Types.ENABLED.equals(key.getKeyStatus())
                                ? IEnumKeyStatus.Types.ENABLED : IEnumKeyStatus.Types.DISABLED)
                        .keyMaterial(key.getKeyMaterial())
                        .publicKey(key.getPublicKey())
                        .origin(key.getOrigin())
                        .expirationModel(key.getExpirationModel())
                        .validTo(key.getValidTo())
                        .signingAlgorithm(AlgorithmMapper.getDefaultAlgorithm(key.getKeySpec(), key.getKeyUsage()))
                        .build());
                created++;
            }
            if (!batch.hasNext()) {
                break;
            }
        }
        log.info("Key material backfill: {} key version row(s) created", created);
    }
}

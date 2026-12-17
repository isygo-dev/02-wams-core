package eu.isygoit.service.impl;

import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyVersionRepository;
import eu.isygoit.service.KeyMaterialStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Key material kept in the key version rows; the columns are protected by the master key converter (US-KMS-007).
 */
@Service
@RequiredArgsConstructor
public class DbKeyMaterialStore implements KeyMaterialStore {

    private final KmsKeyVersionRepository kmsKeyVersionRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<byte[]> loadMaterial(String tenant, String keyId, String versionId) {
        return kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, versionId)
                .map(KmsKeyVersion::getKeyMaterial);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<byte[]> loadPublicKey(String tenant, String keyId, String versionId) {
        return kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, versionId)
                .map(KmsKeyVersion::getPublicKey);
    }

    @Override
    @Transactional
    public void saveMaterial(String tenant, String keyId, String versionId, byte[] material, byte[] publicKey) {
        KmsKeyVersion version = kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, versionId)
                .orElseThrow(() -> new IllegalStateException("Key version not found: " + keyId + "/" + versionId));
        version.setKeyMaterial(material);
        version.setPublicKey(publicKey);
        kmsKeyVersionRepository.save(version);
    }

    @Override
    @Transactional
    public void deleteMaterial(String tenant, String keyId, String versionId) {
        kmsKeyVersionRepository.findByTenantAndKeyIdAndVersionId(tenant, keyId, versionId).ifPresent(version -> {
            version.setKeyMaterial(null);
            version.setPublicKey(null);
            kmsKeyVersionRepository.save(version);
        });
    }
}

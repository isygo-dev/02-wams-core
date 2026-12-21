package eu.isygoit.service.impl;

import eu.isygoit.dto.KmsDtos.*;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.enums.IEnumKeyUsage;
import eu.isygoit.exception.*;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.KmsKeyVersion;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.KmsKeyVersionRepository;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.service.IEncryptionService;
import eu.isygoit.utils.CiphertextEnvelope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Base64;
import java.util.List;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EncryptionService implements IEncryptionService {

    private final KmsKeyRepository kmsKeyRepository;
    private final KmsKeyVersionRepository kmsKeyVersionRepository; // new
    private final ICryptoService cryptoService;

    /**
     * Produce self-describing v2 envelopes (key id + version id) for new ciphertexts. Off by default for rolling upgrades.
     */
    @Value("${app.kms.crypto.envelope-v2:false}")
    private boolean envelopeV2 = false;

    @Override
    public EncryptResponse encrypt(String tenant, EncryptRequest request) {
        log.info("Encrypt for tenant {} keyId {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException(request.getKeyId()));

        if (kmsKey.isExpired()) {
            throw new KeyExpiredException("KMS Key material has expired: " + kmsKey.getKeyId());
        }

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.ENCRYPT_DECRYPT) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for encryption");
        }

        if (request.getEncryptionAlgorithmSpec() == null) {
            throw new WrongAlgorithmException("Encryption algorithm is required");
        }

        try {
            byte[] plaintext = Base64.getDecoder().decode(request.getPlaintext());

            KmsKeyVersion version = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(tenant, kmsKey.getKeyId(),
                            kmsKey.getCurrentVersionId())
                    .filter(KmsKeyVersion::isEnabled)
                    .orElseGet(() -> {
                        log.warn("Current version {} not found for key {}, falling back to last active version",
                                kmsKey.getCurrentVersionId(), kmsKey.getKeyId());
                        KmsKeyVersion activeVersion = kmsKeyVersionRepository
                                .findFirstByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(tenant, kmsKey.getKeyId(), IEnumKeyStatus.Types.ENABLED)
                                .orElseThrow(() -> new NoActiveVersionException(kmsKey.getKeyId()));
                        log.info("Using last active version {} for key {}", activeVersion.getVersionId(), kmsKey.getKeyId());
                        return activeVersion;
                    });

            byte[] keyMaterial;
            if (kmsKey.getKeySpec() != null && kmsKey.getKeySpec().isAsymmetric()) {
                if (version.getPublicKey() == null)
                    throw new AsymmetricKeyMissingPublicKeyException("Asymmetric key has no public key");
                keyMaterial = version.getPublicKey(); // use public key from version
            } else {
                keyMaterial = version.getKeyMaterial();
            }

            // With v2 envelopes the key id and version id are bound to the authenticated data (AAD v2)
            byte[] ciphertext = kmsKey.getKeyStoreId() != null
                    // key of a custom key store: the provider bound to the store, if any, does the work
                    ? cryptoService.encryptDataForStore(kmsKey.getKeyStoreId(), plaintext, keyMaterial, kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(), request.getEncryptionContext(),
                    envelopeV2 ? kmsKey.getKeyId() : null, envelopeV2 ? version.getVersionId() : null)
                    : envelopeV2
                    ? cryptoService.encryptData(plaintext, keyMaterial, kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(), request.getEncryptionContext(),
                    kmsKey.getKeyId(), version.getVersionId())
                    : cryptoService.encryptData(
                    plaintext,
                    keyMaterial,
                    kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(),
                    request.getEncryptionContext()
            );

            // Wrap ciphertext with version ID
            byte[] wrappedCiphertext = envelopeV2
                    ? CiphertextEnvelope.wrapV2(kmsKey.getKeyId(), version.getVersionId(), ciphertext)
                    : CiphertextEnvelope.wrap(version.getVersionId(), ciphertext);

            return EncryptResponse.builder()
                    .ciphertextBlob(Base64.getEncoder().encodeToString(wrappedCiphertext))
                    .keyId(kmsKey.getKeyId())
                    .keyVersionId(version.getVersionId())
                    .build();
        } catch (UnsupportedEncryptionAlgorithmException e) {
            throw e;
        } catch (ManagedException e) {
            // typed errors are not re-wrapped
            throw e;
        } catch (Exception e) {
            log.error("Encrypt failed", e);
            throw new EncryptionException("Encrypt failed", e);
        }
    }

    @Override
    public DecryptResponse decrypt(String tenant, DecryptRequest request) {
        log.info("Decrypt for tenant {}", tenant);
        String keyId = request.getKeyId();
        if (keyId == null) {
            // A v2 envelope names its key: only that key id is looked up, and only in the caller's tenant
            keyId = keyIdFromEnvelope(request.getCiphertextBlob());
            if (keyId == null) throw new MissingKeyIdException("keyId required");
        }
        final String resolvedKeyId = keyId;

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .orElseThrow(() -> new KeyNotFoundException(resolvedKeyId));

        if (!kmsKey.isEnabled()) {
            throw new DisabledKeyException(eu.isygoit.utils.KmsMessages.keyNotEnabled(kmsKey));
        }

        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.ENCRYPT_DECRYPT) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized for decryption");
        }

        if (request.getEncryptionAlgorithmSpec() == null) {
            throw new WrongAlgorithmException("Decryption algorithm is required");
        }

        byte[] wrappedCiphertext;
        try {
            wrappedCiphertext = Base64.getDecoder().decode(request.getCiphertextBlob());
        } catch (Exception e) {
            log.error("Decrypt failed", e);
            throw new DecryptionException("Decrypt failed", e);
        }

        // v2 envelope: the key version is explicit, no fallback and no brute force; typed errors are preserved
        CiphertextEnvelope.Parsed parsed = CiphertextEnvelope.parseV2(wrappedCiphertext);
        if (parsed != null) {
            return decryptV2(tenant, kmsKey, parsed, request);
        }

        try {
            // Extract version ID from envelope (legacy format)
            String versionId = CiphertextEnvelope.unwrapVersionId(wrappedCiphertext);
            byte[] ciphertext = CiphertextEnvelope.unwrapCiphertext(wrappedCiphertext);

            KmsKeyVersion version = null;
            if (versionId != null) {
                version = kmsKeyVersionRepository
                        .findByTenantAndKeyIdAndVersionId(tenant, keyId, versionId)
                        .filter(KmsKeyVersion::isEnabled)
                        .orElse(null);
            }

            // Fallback: if version not found (or disabled), try current version
            if (version == null && kmsKey.getCurrentVersionId() != null) {
                version = kmsKeyVersionRepository
                        .findByTenantAndKeyIdAndVersionId(tenant, keyId, kmsKey.getCurrentVersionId())
                        .filter(KmsKeyVersion::isEnabled)
                        .orElse(null);
            }

            // If still not found or disabled, try all enabled versions (desc order) – optional but safe
            if (version == null || IEnumKeyStatus.Types.ENABLED != version.getKeyStatus()) {
                List<KmsKeyVersion> allVersions = kmsKeyVersionRepository
                        .findByTenantAndKeyIdAndKeyStatusOrderByCreateDateDesc(tenant, keyId, IEnumKeyStatus.Types.ENABLED);
                for (KmsKeyVersion v : allVersions) {
                    try {
                        byte[] plain = tryDecryptWithVersion(v, ciphertext, kmsKey, request);
                        return DecryptResponse.builder()
                                .plaintext(Base64.getEncoder().encodeToString(plain))
                                .keyId(kmsKey.getKeyId())
                                .keyVersionId(v.getVersionId())
                                .build();
                    } catch (Exception ignored) {
                    }
                }
                throw new DecryptionFailedException("No key version could decrypt the data");
            }

            // Decrypt with the resolved version
            byte[] plaintext = decryptWithVersion(version, ciphertext, kmsKey, request);

            return DecryptResponse.builder()
                    .plaintext(Base64.getEncoder().encodeToString(plaintext))
                    .keyId(kmsKey.getKeyId())
                    .keyVersionId(version.getVersionId())
                    .build();
        } catch (Exception e) {
            log.error("Decrypt failed", e);
            throw decryptFailure(e);
        }
    }

    private String keyIdFromEnvelope(String ciphertextBlob) {
        if (ciphertextBlob == null) return null;
        try {
            CiphertextEnvelope.Parsed parsed = CiphertextEnvelope.parseV2(Base64.getDecoder().decode(ciphertextBlob));
            return parsed != null ? parsed.keyId() : null;
        } catch (IllegalArgumentException e) {
            return null; // invalid Base64: reported later (or keyId required)
        }
    }

    private DecryptResponse decryptV2(String tenant, KmsKey kmsKey, CiphertextEnvelope.Parsed parsed, DecryptRequest request) {
        if (!kmsKey.getKeyId().equals(parsed.keyId())) {
            throw new InvalidCipherTextException("Ciphertext was not produced by this key");
        }
        KmsKeyVersion version = kmsKeyVersionRepository
                .findByTenantAndKeyIdAndVersionId(tenant, kmsKey.getKeyId(), parsed.versionId())
                .orElseThrow(() -> new NoActiveVersionException(kmsKey.getKeyId()));
        if (!version.isEnabled()) {
            throw new DisabledKeyException("KMS Key version is not enabled");
        }
        try {
            byte[] plaintext = kmsKey.getKeyStoreId() != null
                    ? cryptoService.decryptDataForStore(kmsKey.getKeyStoreId(), kmsKey.getTenant(), parsed.payload(),
                    version.getKeyMaterial(), kmsKey.getKeySpec(), request.getEncryptionAlgorithmSpec(),
                    request.getEncryptionContext(), kmsKey.getKeyId(), version.getVersionId())
                    : cryptoService.decryptData(
                    kmsKey.getTenant(),
                    parsed.payload(),
                    version.getKeyMaterial(),
                    kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(),
                    request.getEncryptionContext(),
                    kmsKey.getKeyId(),
                    version.getVersionId());
            return DecryptResponse.builder()
                    .plaintext(Base64.getEncoder().encodeToString(plaintext))
                    .keyId(kmsKey.getKeyId())
                    .keyVersionId(version.getVersionId())
                    .build();
        } catch (ManagedException e) {
            throw e;
        } catch (Exception e) {
            log.error("Decrypt failed", e);
            throw decryptFailure(e);
        }
    }

    /**
     * Maps a decrypt failure to a typed error: a managed error is kept (except "no version could decrypt", which stays
     * the historical DecryptionException), an authentication tag / padding failure is an invalid ciphertext.
     */
    private RuntimeException decryptFailure(Exception e) {
        if (e instanceof ManagedException managed && !(e instanceof DecryptionFailedException)) {
            return managed;
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof javax.crypto.AEADBadTagException || t instanceof javax.crypto.BadPaddingException) {
                return new InvalidCipherTextException("Invalid ciphertext", e);
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return new DecryptionException("Decrypt failed", e);
    }

    private byte[] decryptWithVersion(KmsKeyVersion version, byte[] ciphertext,
                                      KmsKey kmsKey, DecryptRequest request) {
        byte[] keyMaterial;
        if (kmsKey.getKeySpec() != null && kmsKey.getKeySpec().isAsymmetric()) {
            // Use private key from version
            keyMaterial = version.getKeyMaterial(); // private key in PKCS#8
        } else {
            keyMaterial = version.getKeyMaterial();
        }
        if (kmsKey.getKeyStoreId() != null) {
            return cryptoService.decryptDataForStore(kmsKey.getKeyStoreId(), kmsKey.getTenant(), ciphertext, keyMaterial,
                    kmsKey.getKeySpec(), request.getEncryptionAlgorithmSpec(), request.getEncryptionContext(), null, null);
        }
        return cryptoService.decryptData(
                kmsKey.getTenant(),
                ciphertext,
                keyMaterial,
                kmsKey.getKeySpec(),
                request.getEncryptionAlgorithmSpec(),
                request.getEncryptionContext()
        );
    }

    private byte[] tryDecryptWithVersion(KmsKeyVersion version, byte[] ciphertext,
                                         KmsKey kmsKey, DecryptRequest request) {
        return decryptWithVersion(version, ciphertext, kmsKey, request);
    }

    @Override
    public ReEncryptResponse reEncrypt(String tenant, ReEncryptRequest request) {
        log.info("ReEncrypt for tenant {} to key {}", tenant, request.getDestinationKeyId());
        if (request.getDestinationKeyId() == null) {
            throw new MissingKeyIdException("destinationKeyId required");
        }

        // The source key may be omitted when the ciphertext is a v2 envelope that names it
        String sourceKeyId = request.getSourceKeyId();
        if (sourceKeyId == null && request.getCiphertextBlob() != null) {
            try {
                CiphertextEnvelope.Parsed parsed = CiphertextEnvelope.parseV2(
                        Base64.getDecoder().decode(request.getCiphertextBlob()));
                if (parsed != null) sourceKeyId = parsed.keyId();
            } catch (IllegalArgumentException ignored) {
                // invalid Base64: reported by decrypt below
            }
        }

        // 1. Decrypt with the source key (envelope aware, typed errors preserved)
        DecryptResponse decrypted = decrypt(tenant, DecryptRequest.builder()
                .keyId(sourceKeyId)
                .ciphertextBlob(request.getCiphertextBlob())
                .encryptionContext(request.getSourceEncryptionContext())
                .grantTokens(request.getGrantTokens())
                .encryptionAlgorithmSpec(request.getSourceEncryptionAlgorithmSpec())
                .build());

        // 2. Encrypt with the destination key (current version); the plaintext never leaves the service
        EncryptResponse encrypted = encrypt(tenant, EncryptRequest.builder()
                .keyId(request.getDestinationKeyId())
                .plaintext(decrypted.getPlaintext())
                .encryptionContext(request.getDestinationEncryptionContext())
                .grantTokens(request.getGrantTokens())
                .encryptionAlgorithmSpec(request.getDestinationEncryptionAlgorithmSpec())
                .build());
        decrypted.setPlaintext(null);

        return ReEncryptResponse.builder()
                .ciphertextBlob(encrypted.getCiphertextBlob())
                .sourceKeyId(decrypted.getKeyId())
                .destinationKeyId(encrypted.getKeyId())
                .destinationKeyVersionId(encrypted.getKeyVersionId())
                .destinationEncryptionAlgorithmSpec(request.getDestinationEncryptionAlgorithmSpec())
                .build();
    }
}
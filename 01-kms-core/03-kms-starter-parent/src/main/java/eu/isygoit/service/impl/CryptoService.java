package eu.isygoit.service.impl;

import eu.isygoit.dto.data.KeyPairMaterial;
import eu.isygoit.enums.IEnumKeySpec;
import eu.isygoit.enums.IEnumSignatureAlgorithm;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsAuditLog;
import eu.isygoit.repository.DigesterConfigRepository;
import eu.isygoit.repository.KmsAuditLogRepository;
import eu.isygoit.repository.PEBConfigRepository;
import eu.isygoit.service.ICryptoService;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.jasypt.digest.StringDigester;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.util.password.PasswordEncryptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Service
public class CryptoService implements ICryptoService {

    @Autowired
    private PEBConfigRepository pebConfigRepository;

    @Autowired
    private DigesterConfigRepository digesterConfigRepository;

    @Autowired
    private KmsAuditLogRepository kmsAuditLogRepository;

    /**
     * RSAES-PKCS1-v1_5 is vulnerable to padding-oracle attacks: refused for new encryptions unless explicitly enabled.
     */
    @Value("${app.kms.crypto.allow-rsa-pkcs1:false}")
    private boolean allowRsaPkcs1 = false;

    /**
     * RSAES-OAEP with SHA-1 is only accepted for new encryptions when explicitly enabled.
     */
    @Value("${app.kms.crypto.allow-rsa-oaep-sha1:false}")
    private boolean allowRsaOaepSha1 = false;

    /**
     * Time to live of the parsed-key cache in seconds; 0 disables it.
     */
    @Value("${app.kms.cache.key-ttl-seconds:60}")
    private long keyCacheTtlSeconds = 60;

    // The JCA primitives live in SoftwareCryptoProvider, the Jasypt helpers in PasswordCryptoHelper (US-KMS-030):
    // this class keeps the ICryptoService facade, the configuration and the audit based counters.

    @Autowired(required = false)
    private CryptoProviderRegistry providerRegistry;

    private volatile SoftwareCryptoProvider softwareProvider;
    private volatile PasswordCryptoHelper passwordHelper;

    private SoftwareCryptoProvider provider() {
        SoftwareCryptoProvider p = softwareProvider;
        if (p == null) {
            synchronized (this) {
                if (softwareProvider == null) {
                    softwareProvider = new SoftwareCryptoProvider(allowRsaPkcs1, allowRsaOaepSha1, keyCacheTtlSeconds);
                }
                p = softwareProvider;
            }
        }
        return p;
    }

    private PasswordCryptoHelper helper() {
        PasswordCryptoHelper h = passwordHelper;
        if (h == null) {
            synchronized (this) {
                if (passwordHelper == null) {
                    passwordHelper = new PasswordCryptoHelper(pebConfigRepository, digesterConfigRepository);
                }
                h = passwordHelper;
            }
        }
        return h;
    }

    @Override
    public StringEncryptor getPebEncryptor(String tenant) {
        return helper().getPebEncryptor(tenant);
    }

    @Override
    public StringDigester getDigestEncryptor(String tenant) {
        return helper().getDigestEncryptor(tenant);
    }

    @Override
    public PasswordEncryptor getPasswordEncryptor(String tenant) {
        return helper().getPasswordEncryptor(tenant);
    }

    @Override
    public byte[] decryptKeyMaterial(String tenant, @NotNull byte[] encryptedKeyMaterial, @NotNull byte[] importToken) {
        return helper().decryptKeyMaterial(tenant, encryptedKeyMaterial, importToken);
    }

    @Override
    public KeyPairMaterial generateKeyMaterial(IEnumKeySpec.Types keySpec) {
        return provider().generateKeyMaterial(keySpec);
    }

    @Override
    public byte[] encryptData(byte[] plaintext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext) {
        return provider().encryptData(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext);
    }

    @Override
    public byte[] encryptData(byte[] plaintext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext,
                              String keyId, String versionId) {
        return provider().encryptData(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext,
                keyId, versionId);
    }

    @Override
    public byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext) {
        return provider().decryptData(tenant, ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext);
    }

    @Override
    public byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext,
                              String keyId, String versionId) {
        return provider().decryptData(tenant, ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec,
                encryptionContext, keyId, versionId);
    }

    @Override
    public byte[] encryptDataForStore(Long keyStoreId, byte[] plaintext, byte[] keyMaterial,
                                      IEnumKeySpec.Types keySpec, String encryptionAlgorithmSpec,
                                      Map<String, String> encryptionContext, String keyId, String versionId) {
        eu.isygoit.service.CryptoProvider external = providerRegistry == null ? null
                : providerRegistry.forKeyStore(keyStoreId).orElse(null);
        if (external == null) {
            return ICryptoService.super.encryptDataForStore(keyStoreId, plaintext, keyMaterial, keySpec,
                    encryptionAlgorithmSpec, encryptionContext, keyId, versionId);
        }
        return keyId != null && versionId != null
                ? external.encryptData(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext, keyId, versionId)
                : external.encryptData(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext);
    }

    @Override
    public byte[] decryptDataForStore(Long keyStoreId, String tenant, byte[] ciphertext, byte[] keyMaterial,
                                      IEnumKeySpec.Types keySpec, String encryptionAlgorithmSpec,
                                      Map<String, String> encryptionContext, String keyId, String versionId) {
        eu.isygoit.service.CryptoProvider external = providerRegistry == null ? null
                : providerRegistry.forKeyStore(keyStoreId).orElse(null);
        if (external == null) {
            return ICryptoService.super.decryptDataForStore(keyStoreId, tenant, ciphertext, keyMaterial, keySpec,
                    encryptionAlgorithmSpec, encryptionContext, keyId, versionId);
        }
        return keyId != null && versionId != null
                ? external.decryptData(tenant, ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext, keyId, versionId)
                : external.decryptData(tenant, ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec, encryptionContext);
    }

    @Override
    public byte[] signData(byte[] message, byte[] keyMaterial, IEnumSignatureAlgorithm algorithm) {
        return provider().signData(message, keyMaterial, algorithm);
    }

    @Override
    public boolean verifySignature(byte[] message, byte[] signatureBytes, byte[] publicKeyBytes, IEnumSignatureAlgorithm algorithm) {
        return provider().verifySignature(message, signatureBytes, publicKeyBytes, algorithm);
    }

    @Override
    public Map<String, byte[]> generateDataKey(byte[] keyMaterial, Integer keySize) {
        return provider().generateDataKey(keyMaterial, keySize);
    }

    @Override
    public KeyPairMaterial generateWrappingKey() {
        return provider().generateWrappingKey();
    }

    @Override
    public byte[] generateImportToken() {
        return provider().generateImportToken();
    }

    @Override
    public byte[] decryptWithPrivateKey(byte[] privateKeyDer, byte[] ciphertext) throws Exception {
        return provider().decryptWithPrivateKey(privateKeyDer, ciphertext);
    }

    @Override
    public long getEncryptCount(String tenant, String keyId) {
        return kmsAuditLogRepository.countByTenantAndActionAndKeyId(tenant, IKmsActionType.Types.ENCRYPT, keyId);
    }

    @Override
    public long getDecryptCount(String tenant, String keyId) {
        return kmsAuditLogRepository.countByTenantAndActionAndKeyId(tenant, IKmsActionType.Types.DECRYPT, keyId);
    }

    @Override
    public LocalDateTime getLastUsedDate(String tenant, String keyId) {
        return kmsAuditLogRepository.findFirstByTenantAndKeyIdOrderByTimestampDesc(tenant, keyId)
                .map(KmsAuditLog::getTimestamp).orElse(null);
    }

    @Override
    public boolean validateKeyIntegrity(byte[] keyMaterial, IEnumKeySpec.Types keySpec) {
        return keyMaterial != null && keyMaterial.length > 0;
    }
}

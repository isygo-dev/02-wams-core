package eu.isygoit.service.impl;

import eu.isygoit.dto.KmsDtos.*;
import eu.isygoit.enums.IEnumKeySpec;
import eu.isygoit.enums.IEnumKeyUsage;
import eu.isygoit.exception.*;
import eu.isygoit.model.KmsAlias;
import eu.isygoit.model.KmsKey;
import eu.isygoit.repository.KmsAliasRepository;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.service.IDataKeyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.KeyGenerator;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DataKeyService implements IDataKeyService {

    /** Same switch as EncryptionService: self-describing v2 envelope (key id + version id) for symmetric data keys. */
    @org.springframework.beans.factory.annotation.Value("${app.kms.crypto.envelope-v2:false}")
    private boolean envelopeV2 = false;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final KmsAliasRepository kmsAliasRepository;
    private final KmsKeyRepository kmsKeyRepository;
    private final ICryptoService cryptoService;

    @Override
    public GenerateDataKeyResponse generateDataKey(String tenant, GenerateDataKeyRequest request) {
        log.info("Generate data key for tenant {} keyId {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException("KMS Key not found: " + request.getKeyId() + " (tenant " + tenant + "); check the key id/alias and the tenant of the caller"));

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

        byte[] plaintextKey = generateDataKeyMaterial(request);

        // Use public key if asymmetric KEK
        byte[] kekMaterial = kekMaterial(kmsKey);

        byte[] encryptedKey;
        String versionId = kmsKey.getCurrentVersionId();
        if (envelopeV2 && versionId != null && (kmsKey.getKeySpec() == null || !kmsKey.getKeySpec().isAsymmetric())) {
            // v2: key id and version id are bound to the authenticated data and carried by the blob, so the data key
            // can be decrypted later without the key id and after a rotation
            encryptedKey = eu.isygoit.utils.CiphertextEnvelope.wrapV2(kmsKey.getKeyId(), versionId,
                    cryptoService.encryptData(plaintextKey, kekMaterial, kmsKey.getKeySpec(),
                            request.getEncryptionAlgorithmSpec(), request.getEncryptionContext(),
                            kmsKey.getKeyId(), versionId));
        } else {
            encryptedKey = cryptoService.encryptData(
                    plaintextKey,
                    kekMaterial,
                    kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(),
                    request.getEncryptionContext()
            );
        }

        return GenerateDataKeyResponse.builder()
                .plaintext(Base64.getEncoder().encodeToString(plaintextKey))
                .ciphertextBlob(Base64.getEncoder().encodeToString(encryptedKey))
                .keyId(kmsKey.getKeyId())
                .keyVersionId(kmsKey.getCurrentVersionId())
                .build();
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private eu.isygoit.repository.KmsKeyVersionRepository kmsKeyVersionRepository;

    /**
     * Key encryption key of the data keys: the material of the current key version (public key for an asymmetric
     * key), falling back to the legacy copy held by the key row for keys without version row (US-KMS-032).
     */
    private byte[] kekMaterial(KmsKey kmsKey) {
        boolean asymmetric = kmsKey.getKeySpec() != null && kmsKey.getKeySpec().isAsymmetric();
        eu.isygoit.model.KmsKeyVersion version = null;
        if (kmsKeyVersionRepository != null && kmsKey.getCurrentVersionId() != null) {
            version = kmsKeyVersionRepository
                    .findByTenantAndKeyIdAndVersionId(kmsKey.getTenant(), kmsKey.getKeyId(), kmsKey.getCurrentVersionId())
                    .orElse(null);
        }
        byte[] material = version == null ? null : (asymmetric ? version.getPublicKey() : version.getKeyMaterial());
        if (material == null) {
            material = asymmetric ? kmsKey.getPublicKey() : kmsKey.getKeyMaterial();
        }
        if (asymmetric && material == null) {
            throw new AsymmetricKEKPublicKeyException("Asymmetric KEK has no public key");
        }
        return material;
    }

    @Override
    public String resolveKeyId(String tenant, String keyIdOrAlias) {
        return new KeyIdResolver(kmsAliasRepository).resolve(tenant, keyIdOrAlias);
    }

    @Override
    public GenerateDataKeyWithoutPlaintextResponse generateDataKeyWithoutPlaintext(
            String tenant, GenerateDataKeyWithoutPlaintextRequest request) {
        GenerateDataKeyResponse base = generateDataKey(tenant, toBaseRequest(request));
        return GenerateDataKeyWithoutPlaintextResponse.builder()
                .ciphertextBlob(base.getCiphertextBlob())
                .keyId(base.getKeyId())
                .build();
    }

    @Override
    public GenerateDataKeyPairResponse generateDataKeyPair(String tenant, GenerateDataKeyPairRequest request) {
        log.info("Generate data key pair for tenant {} keyId {}", tenant, request.getKeyId());

        KmsKey kmsKey = kmsKeyRepository.findByTenantAndKeyId(tenant, request.getKeyId())
                .orElseThrow(() -> new KeyNotFoundException("KMS Key not found: " + request.getKeyId() + " (tenant " + tenant + "); check the key id/alias and the tenant of the caller"));

        if (kmsKey.isExpired()) {
            throw new KeyExpiredException("KMS Key material has expired: " + kmsKey.getKeyId());
        }
        if (!kmsKey.isEnabled()) throw new DisabledKeyException("Key disabled");
        if (kmsKey.getKeyUsage() != IEnumKeyUsage.Types.ENCRYPT_DECRYPT) {
            throw new KeyNotAllowedForUsageException("KMS Key is not authorized to wrap a data key pair");
        }

        IEnumKeySpec.Types pairSpec = request.getKeyPairSpec();
        if (pairSpec == null || !pairSpec.isAsymmetric()
                || !(pairSpec.name().startsWith("RSA") || pairSpec.name().startsWith("ECC_"))) {
            throw new UnsupportedKeyPairSpecException("Unsupported key pair spec: " + pairSpec);
        }

        byte[] privateKey = null;
        try {
            // RSA: key size from the spec; EC: JCA name is "EC" with the curve taken from the spec
            // (the former "ECC" algorithm name does not exist in the JCA)
            String algorithm = pairSpec.name().startsWith("RSA") ? "RSA" : "EC";
            KeyPairGenerator keyGen = KeyPairGenerator.getInstance(algorithm);
            if ("RSA".equals(algorithm)) {
                keyGen.initialize(pairSpec.getKeySizeBits());
            } else {
                keyGen.initialize(new ECGenParameterSpec(pairSpec.getCurveName()));
            }
            KeyPair pair = keyGen.generateKeyPair();
            byte[] publicKey = pair.getPublic().getEncoded();
            privateKey = pair.getPrivate().getEncoded();

            // Wrap the ephemeral private key with the KEK (public key if asymmetric)
            byte[] kekMaterial = kekMaterial(kmsKey);

            byte[] encryptedPrivateKey = cryptoService.encryptData(
                    privateKey,
                    kekMaterial,
                    kmsKey.getKeySpec(),
                    request.getEncryptionAlgorithmSpec(),
                    request.getEncryptionContext()
            );

            return GenerateDataKeyPairResponse.builder()
                    .publicKey(Base64.getEncoder().encodeToString(publicKey))
                    .privateKeyCiphertextBlob(Base64.getEncoder().encodeToString(encryptedPrivateKey))
                    .privateKeyPlaintext(Base64.getEncoder().encodeToString(privateKey))
                    .keyId(kmsKey.getKeyId())
                    .keyPairSpec(request.getKeyPairSpec())
                    .encryptionAlgorithmSpec(algorithm)
                    .keyVersionId(kmsKey.getCurrentVersionId())
                    .build();
        } catch (Exception e) {
            log.error("Data key pair generation failed", e);
            throw new GenerateKeyException("Data key pair generation failed", e);
        } finally {
            if (privateKey != null) {
                java.util.Arrays.fill(privateKey, (byte) 0);
            }
        }
    }

    @Override
    public GenerateDataKeyPairWithoutPlaintextResponse generateDataKeyPairWithoutPlaintext(
            String tenant, GenerateDataKeyPairWithoutPlaintextRequest request) {
        GenerateDataKeyPairResponse base = generateDataKeyPair(tenant, mapToBaseRequest(request));
        return GenerateDataKeyPairWithoutPlaintextResponse.builder()
                .publicKey(base.getPublicKey())
                .privateKeyCiphertextBlob(base.getPrivateKeyCiphertextBlob())
                .keyId(base.getKeyId())
                .keyVersionId(base.getKeyVersionId())
                .keyPairSpec(base.getKeyPairSpec())
                .encryptionAlgorithmSpec(base.getEncryptionAlgorithmSpec())
                .build();
    }

    @Override
    public GenerateRandomResponse generateRandom(GenerateRandomRequest request) {
        byte[] random = new byte[request.getNumberOfBytes()];
        SECURE_RANDOM.nextBytes(random);
        return GenerateRandomResponse.builder()
                .plaintext(Base64.getEncoder().encodeToString(random))
                .build();
    }

    private GenerateDataKeyPairRequest mapToBaseRequest(GenerateDataKeyPairWithoutPlaintextRequest request) {
        return GenerateDataKeyPairRequest.builder()
                .keyId(request.getKeyId())
                .keyPairSpec(request.getKeyPairSpec())
                .encryptionContext(request.getEncryptionContext())
                .encryptionAlgorithmSpec(request.getEncryptionAlgorithmSpec())
                .build();
    }

    private GenerateDataKeyRequest toBaseRequest(GenerateDataKeyWithoutPlaintextRequest request) {
        return GenerateDataKeyRequest.builder()
                .keyId(request.getKeyId())
                .keySize(request.getKeySize())
                .keySpec(request.getKeySpec())
                .encryptionContext(request.getEncryptionContext())
                .encryptionAlgorithmSpec(request.getEncryptionAlgorithmSpec())
                .build();
    }

    /**
     * Data key generation parity with AWS: at most one of keySize (bits), keySpec (AES_128 / AES_256) and
     * numberOfBytes (1-1024). No selector keeps the historical default (AES-256). 16/24/32 bytes give an AES key,
     * any other length a raw random key.
     */
    private byte[] generateDataKeyMaterial(GenerateDataKeyRequest request) {
        int selectors = (request.getKeySize() != null ? 1 : 0)
                + (request.getKeySpec() != null ? 1 : 0)
                + (request.getNumberOfBytes() != null ? 1 : 0);
        if (selectors > 1) {
            throw new WrongKeySizeException("Provide only one of keySize, keySpec and numberOfBytes");
        }
        if (request.getKeySpec() != null) {
            switch (request.getKeySpec()) {
                case "AES_128":
                    return generateAesKey(128);
                case "AES_256":
                    return generateAesKey(256);
                default:
                    throw new WrongKeySizeException("Unsupported data key spec: " + request.getKeySpec());
            }
        }
        if (request.getNumberOfBytes() != null) {
            int n = request.getNumberOfBytes();
            if (n < 1 || n > 1024) {
                throw new WrongKeySizeException("numberOfBytes must be between 1 and 1024");
            }
            if (n == 16 || n == 24 || n == 32) {
                return generateAesKey(n * 8);
            }
            byte[] raw = new byte[n];
            SECURE_RANDOM.nextBytes(raw);
            return raw;
        }
        int keySize = (request.getKeySize() != null) ? request.getKeySize() : 256;
        return generateAesKey(keySize);
    }

    byte[] generateAesKey(int bits) {
        try {
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(bits);
            return kg.generateKey().getEncoded();
        } catch (InvalidParameterException e) {
            throw new WrongKeySizeException("must be equal to 128, 192 or 256", e);
        } catch (NoSuchAlgorithmException e) {
            throw new WrongAlgorithmException("Failed to generate AES key", e);
        }
    }
}
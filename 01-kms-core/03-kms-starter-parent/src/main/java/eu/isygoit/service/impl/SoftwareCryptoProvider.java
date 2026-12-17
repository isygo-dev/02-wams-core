package eu.isygoit.service.impl;

import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.data.KeyPairMaterial;
import eu.isygoit.enums.IEnumKeySpec;
import eu.isygoit.enums.IEnumSignatureAlgorithm;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.exception.*;
import eu.isygoit.model.DigestConfig;
import eu.isygoit.model.KmsAuditLog;
import eu.isygoit.model.PEBConfig;
import eu.isygoit.repository.DigesterConfigRepository;
import eu.isygoit.repository.KmsAuditLogRepository;
import eu.isygoit.repository.PEBConfigRepository;
import eu.isygoit.service.ICryptoService;
import eu.isygoit.utils.AadEncoder;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.jasypt.digest.PooledStringDigester;
import org.jasypt.digest.StringDigester;
import org.jasypt.digest.config.SimpleStringDigesterConfig;
import org.jasypt.encryption.ByteEncryptor;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.encryption.pbe.PooledPBEByteEncryptor;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.jasypt.encryption.pbe.config.SimpleStringPBEConfig;
import org.jasypt.util.password.ConfigurablePasswordEncryptor;
import org.jasypt.util.password.PasswordEncryptor;
import org.jasypt.util.password.StrongPasswordEncryptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Software (JCA) implementation of the cryptographic primitives: key generation, symmetric/asymmetric/hybrid
 * encryption with AAD, signatures, data keys, import wrapping keys (US-KMS-030). Stateless apart from the parsed-key
 * cache; the algorithm gates and the cache time to live are given by the owner ({@link CryptoService}).
 */
@Slf4j
public class SoftwareCryptoProvider implements eu.isygoit.service.CryptoProvider {

    /** RSAES-PKCS1-v1_5 is refused for new encryptions unless enabled. */
    private final boolean allowRsaPkcs1;

    /** RSAES-OAEP with SHA-1 is only accepted for new encryptions when enabled. */
    private final boolean allowRsaOaepSha1;

    /** Time to live of the parsed-key cache in seconds; 0 disables it. */
    private final long keyCacheTtlSeconds;

    @Override
    public String id() {
        return "software";
    }

    public SoftwareCryptoProvider(boolean allowRsaPkcs1, boolean allowRsaOaepSha1, long keyCacheTtlSeconds) {
        this.allowRsaPkcs1 = allowRsaPkcs1;
        this.allowRsaOaepSha1 = allowRsaOaepSha1;
        this.keyCacheTtlSeconds = keyCacheTtlSeconds;
    }

    /** One thread-safe SecureRandom shared by all crypto code (no per-call seeding cost). */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private volatile Cache<String, Key> parsedKeyCache;

    private Cache<String, Key> parsedKeyCache() {
        Cache<String, Key> c = parsedKeyCache;
        if (c == null) {
            synchronized (this) {
                if (parsedKeyCache == null) {
                    parsedKeyCache = Caffeine.newBuilder()
                            .maximumSize(500)
                            .expireAfterWrite(Math.max(keyCacheTtlSeconds, 1), TimeUnit.SECONDS)
                            .build();
                }
                c = parsedKeyCache;
            }
        }
        return c;
    }

    /**
     * Parses a PKCS#8 / X.509 key, reusing a previously parsed instance of the very same key bytes for a short
     * time. The cache key is a digest of the encoded key, so a changed key can never be served from the cache
     * and no eviction hook is needed; parsed keys stay in memory only.
     */
    private Key parseKey(String algorithm, byte[] encoded, boolean isPrivate) throws GeneralSecurityException {
        if (keyCacheTtlSeconds <= 0) {
            return parseKeyUncached(algorithm, encoded, isPrivate);
        }
        String cacheKey = algorithm + (isPrivate ? ":priv:" : ":pub:")
                + java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(encoded));
        Key cached = parsedKeyCache().getIfPresent(cacheKey);
        if (cached == null) {
            cached = parseKeyUncached(algorithm, encoded, isPrivate);
            parsedKeyCache().put(cacheKey, cached);
        }
        return cached;
    }

    private Key parseKeyUncached(String algorithm, byte[] encoded, boolean isPrivate) throws GeneralSecurityException {
        KeyFactory factory = KeyFactory.getInstance(algorithm);
        return isPrivate
                ? factory.generatePrivate(new PKCS8EncodedKeySpec(encoded))
                : factory.generatePublic(new X509EncodedKeySpec(encoded));
    }

    public KeyPairMaterial generateKeyMaterial(IEnumKeySpec.Types keySpec) {
        try {
            switch (keySpec) {
                case SYMMETRIC_DEFAULT:
                    KeyGenerator aesGen = KeyGenerator.getInstance("AES");
                    aesGen.init(keySpec.getKeySizeBits());
                    return new KeyPairMaterial(aesGen.generateKey().getEncoded(), null);

                case HMAC_224:
                    KeyGenerator hmac224 = KeyGenerator.getInstance("HmacSHA224");
                    hmac224.init(224);
                    return new KeyPairMaterial(hmac224.generateKey().getEncoded(), null);
                case HMAC_256:
                    KeyGenerator hmac256 = KeyGenerator.getInstance("HmacSHA256");
                    hmac256.init(256);
                    return new KeyPairMaterial(hmac256.generateKey().getEncoded(), null);
                case HMAC_384:
                    KeyGenerator hmac384 = KeyGenerator.getInstance("HmacSHA384");
                    hmac384.init(384);
                    return new KeyPairMaterial(hmac384.generateKey().getEncoded(), null);
                case HMAC_512:
                    KeyGenerator hmac512 = KeyGenerator.getInstance("HmacSHA512");
                    hmac512.init(512);
                    return new KeyPairMaterial(hmac512.generateKey().getEncoded(), null);

                case RSA_2048:
                case RSA_3072:
                case RSA_4096:
                    KeyPairGenerator rsaGen = KeyPairGenerator.getInstance("RSA");
                    rsaGen.initialize(keySpec.getKeySizeBits());
                    KeyPair rsaPair = rsaGen.generateKeyPair();
                    return new KeyPairMaterial(rsaPair.getPrivate().getEncoded(), rsaPair.getPublic().getEncoded());

                case ECC_NIST_P256:
                case ECC_NIST_P384:
                case ECC_NIST_P521:
                case ECC_SECG_P256K1:
                    KeyPairGenerator ecGen = KeyPairGenerator.getInstance("EC");
                    ecGen.initialize(new ECGenParameterSpec(keySpec.getCurveName()));
                    KeyPair ecPair = ecGen.generateKeyPair();
                    return new KeyPairMaterial(ecPair.getPrivate().getEncoded(), ecPair.getPublic().getEncoded());

                case SM2:
                    throw new KeySpecNotYetSupportedException("SM2 not yet implemented");
                default:
                    throw new KeySpecNotSupportedException("Unsupported key spec: " + keySpec);
            }
        } catch (Exception e) {
            log.error("Key generation failed for spec: {}", keySpec, e);
            throw new GenerateKeyException("Key generation failed: " + keySpec, e);
        }
    }

    // -----------------------------------------------------------------
    //  ENCRYPTION / DECRYPTION
    // -----------------------------------------------------------------

    public byte[] encryptData(byte[] plaintext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext) {
        return encryptWithAad(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, AadEncoder.legacy(encryptionContext));
    }

    public byte[] encryptData(byte[] plaintext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext,
                              String keyId, String versionId) {
        return encryptWithAad(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec,
                AadEncoder.v2(encryptionContext, keyId, versionId));
    }

    private byte[] encryptWithAad(byte[] plaintext, byte[] keyMaterial,
                                  IEnumKeySpec.Types keySpec,
                                  String encryptionAlgorithmSpec,
                                  byte[] aad) {
        if (plaintext == null) {
            throw new EncryptionException("Plaintext is required");
        }
        if (keyMaterial == null || keyMaterial.length == 0) {
            throw new EncryptionException("Key material is required");
        }
        try {
            // An empty plaintext is valid: AES-GCM produces IV + authentication tag, which round-trips on decrypt.
            if (keySpec != null && keySpec.isAsymmetric()) {
                return hybridEncrypt(plaintext, keyMaterial, keySpec, encryptionAlgorithmSpec, aad);
            } else {
                return symmetricEncrypt(plaintext, keyMaterial, aad);
            }
        } catch (ManagedException e) {
            // Typed errors (e.g. InvalidKeyLengthException) keep their type
            throw e;
        } catch (Exception e) {
            log.error("Encryption failed", e);
            throw new EncryptionException("Encryption failed", e);
        }
    }

    public byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext) {
        return decryptWithAad(ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec, AadEncoder.legacy(encryptionContext));
    }

    public byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial,
                              IEnumKeySpec.Types keySpec,
                              String encryptionAlgorithmSpec,
                              Map<String, String> encryptionContext,
                              String keyId, String versionId) {
        return decryptWithAad(ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec,
                AadEncoder.v2(encryptionContext, keyId, versionId));
    }

    private byte[] decryptWithAad(byte[] ciphertext, byte[] keyMaterial,
                                  IEnumKeySpec.Types keySpec,
                                  String encryptionAlgorithmSpec,
                                  byte[] aad) {
        if (ciphertext == null || ciphertext.length < 2)
            throw new InvalidCipherTextException("Invalid or short ciphertext");
        try {
            if (keySpec != null && keySpec.isAsymmetric()) {
                return hybridDecrypt(ciphertext, keyMaterial, keySpec, encryptionAlgorithmSpec, aad);
            } else {
                return symmetricDecrypt(ciphertext, keyMaterial, aad);
            }
        } catch (AEADBadTagException e) {
            log.error("Decryption failed due to bad tag/context", e);
            throw new CryptBadTagException("Bad tag/context in ciphertext");
        } catch (BadPaddingException e) {
            log.error("Decryption failed due to bad padding", e);
            throw new CryptBadPaddingException("Bad padding, possibly wrong key or corrupted data");
        } catch (GeneralSecurityException e) {
            log.error("Decryption failed due to security error", e);
            throw new CryptSecurityException("Decryption failed: " + e.getMessage());
        }
    }

    // -----------------------------------------------------------------
    //  HYBRID ENCRYPTION (RSA + AES)
    // -----------------------------------------------------------------

    private byte[] hybridEncrypt(byte[] plaintext, byte[] publicKeyMaterial,
                                 IEnumKeySpec.Types keySpec,
                                 String algorithmSpec,
                                 byte[] aad) throws Exception {
        // 1. Ephemeral AES-256 key
        SecretKey aesKey = generateAESKey(256);

        // 2. Encrypt data with AES/GCM + AAD
        byte[] iv = new byte[12];
        SECURE_RANDOM.nextBytes(iv);
        Cipher aesCipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, iv);
        aesCipher.init(Cipher.ENCRYPT_MODE, aesKey, gcmSpec);
        if (aad != null && aad.length > 0) {
            aesCipher.updateAAD(aad);
        }
        byte[] encryptedData = aesCipher.doFinal(plaintext);

        // 3. Encrypt AES key with RSA public key (selected padding)
        PublicKey rsaPublicKey = (PublicKey) parseKey("RSA", publicKeyMaterial, false);
        String rsaTransform = mapAlgorithmSpecToRsaPadding(algorithmSpec, true);
        Cipher rsaCipher = Cipher.getInstance(rsaTransform);
        rsaCipher.init(Cipher.ENCRYPT_MODE, rsaPublicKey);
        byte[] encryptedAesKey = rsaCipher.doFinal(aesKey.getEncoded());

        // 4. Pack result
        byte[] result = new byte[2 + encryptedAesKey.length + iv.length + encryptedData.length];
        int pos = 0;
        result[pos++] = (byte) ((encryptedAesKey.length >> 8) & 0xFF);
        result[pos++] = (byte) (encryptedAesKey.length & 0xFF);
        System.arraycopy(encryptedAesKey, 0, result, pos, encryptedAesKey.length);
        pos += encryptedAesKey.length;
        System.arraycopy(iv, 0, result, pos, iv.length);
        pos += iv.length;
        System.arraycopy(encryptedData, 0, result, pos, encryptedData.length);
        return result;
    }

    private byte[] hybridDecrypt(byte[] ciphertext, byte[] privateKeyMaterial,
                                 IEnumKeySpec.Types keySpec,
                                 String algorithmSpec,
                                 byte[] aad) {
        if (ciphertext == null || ciphertext.length < 2)
            throw new InvalidCipherTextException("Invalid or short ciphertext");
        try {
            int encKeyLen = ((ciphertext[0] & 0xFF) << 8) | (ciphertext[1] & 0xFF);
            if (ciphertext.length < 2 + encKeyLen + 12) throw new MalformedCipherTextException("Malformed ciphertext");
            int pos = 2;
            byte[] encAesKey = new byte[encKeyLen];
            System.arraycopy(ciphertext, pos, encAesKey, 0, encKeyLen);
            pos += encKeyLen;
            byte[] iv = new byte[12];
            System.arraycopy(ciphertext, pos, iv, 0, 12);
            pos += 12;
            byte[] encryptedData = new byte[ciphertext.length - pos];
            System.arraycopy(ciphertext, pos, encryptedData, 0, encryptedData.length);

            // Decrypt AES key with RSA private key
            PrivateKey rsaPrivateKey = (PrivateKey) parseKey("RSA", privateKeyMaterial, true);
            String rsaTransform = mapAlgorithmSpecToRsaPadding(algorithmSpec, false);
            Cipher rsaCipher = Cipher.getInstance(rsaTransform);
            rsaCipher.init(Cipher.DECRYPT_MODE, rsaPrivateKey);
            byte[] aesKeyBytes = rsaCipher.doFinal(encAesKey);

            // Decrypt data with AES/GCM + AAD
            SecretKeySpec aesKeySpec = new SecretKeySpec(aesKeyBytes, "AES");
            Cipher aesCipher = Cipher.getInstance("AES/GCM/NoPadding");
            GCMParameterSpec gcmSpec = new GCMParameterSpec(128, iv);
            aesCipher.init(Cipher.DECRYPT_MODE, aesKeySpec, gcmSpec);
            if (aad != null && aad.length > 0) {
                aesCipher.updateAAD(aad);
            }
            return aesCipher.doFinal(encryptedData);
        } catch (AEADBadTagException e) {
            log.error("Decryption failed due to bad tag/context", e);
            throw new CryptBadTagException("Bad tag/context in ciphertext", e);
        } catch (BadPaddingException e) {
            log.error("Decryption failed due to bad padding", e);
            throw new CryptBadPaddingException("Bad padding, possibly wrong key or corrupted data", e);
        } catch (GeneralSecurityException e) {
            log.error("Decryption failed due to security error", e);
            throw new CryptSecurityException("Decryption failed: ", e);
        }
    }

    // -----------------------------------------------------------------
    //  SYMMETRIC ENCRYPTION (AES/GCM) with AAD
    // -----------------------------------------------------------------

    private byte[] symmetricEncrypt(byte[] plaintext, byte[] key, byte[] aad) throws Exception {
        if (key.length != 16 && key.length != 24 && key.length != 32)
            throw new InvalidKeyLengthException("AES key length must be 16,24,32 bytes");
        byte[] iv = new byte[12];
        SECURE_RANDOM.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec spec = new GCMParameterSpec(128, iv);
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, spec);
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        byte[] encrypted = cipher.doFinal(plaintext);
        byte[] result = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, result, 0, iv.length);
        System.arraycopy(encrypted, 0, result, iv.length, encrypted.length);
        return result;
    }

    private byte[] symmetricDecrypt(byte[] ciphertext, byte[] key, byte[] aad) throws InvalidKeyException, IllegalBlockSizeException, BadPaddingException, NoSuchPaddingException, NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        if (ciphertext == null || ciphertext.length < 12)
            throw new InvalidCipherTextException("Invalid or short ciphertext");
        if (key.length != 16 && key.length != 24 && key.length != 32)
            throw new InvalidKeyLengthException("AES key length must be 16,24,32 bytes");
        byte[] iv = new byte[12];
        System.arraycopy(ciphertext, 0, iv, 0, 12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        GCMParameterSpec spec = new GCMParameterSpec(128, iv);
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        cipher.init(Cipher.DECRYPT_MODE, keySpec, spec);
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(ciphertext, 12, ciphertext.length - 12);
    }

    private SecretKey generateAESKey(int bits) throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(bits);
        return kg.generateKey();
    }

    /**
     * Maps the requested algorithm spec to a JCA transformation. A blank spec keeps the historical
     * default (OAEP-SHA-256); an unknown spec is rejected instead of silently falling back.
     * For new encryptions, PKCS#1 v1.5 and OAEP-SHA-1 require an explicit flag; decryption still
     * accepts them (and tolerates an unknown spec) so that ciphertexts produced earlier remain readable.
     */
    private String mapAlgorithmSpecToRsaPadding(String spec, boolean forEncryption) {
        if (!StringUtils.hasText(spec)) return "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
        switch (spec) {
            case "RSAES_OAEP_SHA_1":
                if (forEncryption && !allowRsaOaepSha1) {
                    throw new UnsupportedEncryptionAlgorithmException("Algorithm not enabled: " + spec);
                }
                return "RSA/ECB/OAEPWithSHA-1AndMGF1Padding";
            case "RSAES_OAEP_SHA_256":
                return "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
            case "RSAES_PKCS1_V1_5":
                if (forEncryption && !allowRsaPkcs1) {
                    throw new UnsupportedEncryptionAlgorithmException("Algorithm not enabled: " + spec);
                }
                return "RSA/ECB/PKCS1Padding";
            default:
                if (forEncryption) {
                    throw new UnsupportedEncryptionAlgorithmException("Unsupported encryption algorithm for RSA keys: " + spec);
                }
                // Decryption stays lenient (existing clients may send a non-RSA spec); a wrong padding fails on its own
                log.warn("Unknown algorithm spec on decrypt: {}, using default OAEP-SHA-256", spec);
                return "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
        }
    }

    // -----------------------------------------------------------------
    //  SIGNATURE & OTHER METHODS
    // -----------------------------------------------------------------

    public byte[] signData(byte[] message, byte[] keyMaterial, IEnumSignatureAlgorithm algorithm) {
        try {
            Signature signature = Signature.getInstance(algorithm.getJavaAlgorithm());
            PrivateKey privateKey = (PrivateKey) parseKey(algorithm.getKeyAlgorithm(), keyMaterial, true);
            if (algorithm.getPssSpec() != null) signature.setParameter(algorithm.getPssSpec());
            signature.initSign(privateKey);
            signature.update(message);
            return signature.sign();
        } catch (Exception e) {
            log.error("Signing failed", e);
            throw new SignDataException("Signing failed", e);
        }
    }

    public boolean verifySignature(byte[] message, byte[] signatureBytes, byte[] publicKeyBytes, IEnumSignatureAlgorithm algorithm) {
        try {
            Signature sig = Signature.getInstance(algorithm.getJavaAlgorithm());
            PublicKey publicKey = (PublicKey) parseKey(algorithm.getKeyAlgorithm(), publicKeyBytes, false);
            if (algorithm.getPssSpec() != null) sig.setParameter(algorithm.getPssSpec());
            sig.initVerify(publicKey);
            sig.update(message);
            return sig.verify(signatureBytes);
        } catch (Exception e) {
            log.error("Verification failed", e);
            return false;
        }
    }

    public Map<String, byte[]> generateDataKey(byte[] keyMaterial, Integer keySize) {
        try {
            int size = (keySize != null) ? keySize : 256;
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(size);
            byte[] plain = kg.generateKey().getEncoded();
            byte[] encrypted = symmetricEncrypt(plain, keyMaterial, null);
            return Map.of("plaintextKey", plain, "encryptedKey", encrypted);
        } catch (ManagedException e) {
            throw e;
        } catch (Exception e) {
            log.error("Generate data key failed", e);
            throw new GenerateKeyException("Generate data key failed", e);
        }
    }

    public KeyPairMaterial generateWrappingKey() {
        return generateKeyMaterial(IEnumKeySpec.Types.RSA_2048);
    }

    public byte[] generateImportToken() {
        byte[] token = new byte[32];
        SECURE_RANDOM.nextBytes(token);
        return token;
    }

    public byte[] decryptWithPrivateKey(byte[] privateKeyDer, byte[] ciphertext) throws Exception {
        try {
            PrivateKey privateKey = (PrivateKey) parseKey("RSA", privateKeyDer, true);
            // Use OAEP with SHA-256 (matches the wrapping encryption)
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            cipher.init(Cipher.DECRYPT_MODE, privateKey);
            return cipher.doFinal(ciphertext);
        } catch (Exception e) {
            log.error("Failed to decrypt with private wrapping key", e);
            throw new CryptSecurityException("Private key decryption failed", e);
        }
    }

}

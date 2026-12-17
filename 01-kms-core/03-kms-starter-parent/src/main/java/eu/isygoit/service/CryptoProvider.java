package eu.isygoit.service;

import eu.isygoit.dto.data.KeyPairMaterial;
import eu.isygoit.enums.IEnumKeySpec;
import eu.isygoit.enums.IEnumSignatureAlgorithm;

import java.util.Map;

/**
 * SPI of the cryptographic primitives (US-KMS-030). The default implementation is the software (JCA) provider; a
 * provider backed by an HSM or an external key manager can be registered as a Spring bean and bound to custom key
 * stores with {@link #supportsKeyStore(Long)}.
 */
public interface CryptoProvider {

    /**
     * Identifier of the provider (for logs and diagnostics).
     */
    String id();

    /**
     * Whether keys of this custom key store are handled by this provider instead of the software one.
     */
    default boolean supportsKeyStore(Long keyStoreId) {
        return false;
    }

    KeyPairMaterial generateKeyMaterial(IEnumKeySpec.Types keySpec);

    byte[] encryptData(byte[] plaintext, byte[] keyMaterial, IEnumKeySpec.Types keySpec,
                       String encryptionAlgorithmSpec, Map<String, String> encryptionContext);

    byte[] encryptData(byte[] plaintext, byte[] keyMaterial, IEnumKeySpec.Types keySpec,
                       String encryptionAlgorithmSpec, Map<String, String> encryptionContext,
                       String keyId, String versionId);

    byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial, IEnumKeySpec.Types keySpec,
                       String encryptionAlgorithmSpec, Map<String, String> encryptionContext);

    byte[] decryptData(String tenant, byte[] ciphertext, byte[] keyMaterial, IEnumKeySpec.Types keySpec,
                       String encryptionAlgorithmSpec, Map<String, String> encryptionContext,
                       String keyId, String versionId);

    byte[] signData(byte[] message, byte[] keyMaterial, IEnumSignatureAlgorithm algorithm);

    boolean verifySignature(byte[] message, byte[] signatureBytes, byte[] publicKeyBytes, IEnumSignatureAlgorithm algorithm);

    Map<String, byte[]> generateDataKey(byte[] keyMaterial, Integer keySize);

    KeyPairMaterial generateWrappingKey();

    byte[] generateImportToken();

    byte[] decryptWithPrivateKey(byte[] privateKeyDer, byte[] ciphertext) throws Exception;
}

package eu.isygoit.service;

import java.util.Optional;

/**
 * Where the material of a key version is kept (US-KMS-030). The default implementation is the encrypted database
 * ({@code DbKeyMaterialStore}, protected by the master key of US-KMS-007); it is the single entry point readers should
 * use, which is what allows the duplicated material of `KmsKey` to be dropped (US-KMS-032) and an HSM or an external
 * store to be plugged in.
 */
public interface KeyMaterialStore {

    /**
     * Secret / private material of the version (symmetric key, HMAC key or PKCS#8 private key), if held here.
     */
    Optional<byte[]> loadMaterial(String tenant, String keyId, String versionId);

    /**
     * Public key of the version (X.509), if any.
     */
    Optional<byte[]> loadPublicKey(String tenant, String keyId, String versionId);

    /**
     * Stores the material of an existing version.
     */
    void saveMaterial(String tenant, String keyId, String versionId, byte[] material, byte[] publicKey);

    /**
     * Removes the material of a version (the version row is kept).
     */
    void deleteMaterial(String tenant, String keyId, String versionId);
}

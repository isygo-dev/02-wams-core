package eu.isygoit.dto.data;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Raw key material produced by the crypto layer.
 * <p>
 * The private part is a secret: it is never serialized to JSON and never printed by {@link #toString()}.
 * Only in-process access through {@link #privateKey()} is possible.
 *
 * @param privateKey the private (or symmetric secret) key bytes, PKCS#8 for asymmetric keys
 * @param publicKey  the X.509 public key bytes, null for symmetric/HMAC keys
 */
public record KeyPairMaterial(@JsonIgnore byte[] privateKey, byte[] publicKey) {

    @Override
    public String toString() {
        return "KeyPairMaterial[privateKey=<redacted>, publicKey="
                + (publicKey == null ? "null" : "<" + publicKey.length + " bytes>") + "]";
    }
}

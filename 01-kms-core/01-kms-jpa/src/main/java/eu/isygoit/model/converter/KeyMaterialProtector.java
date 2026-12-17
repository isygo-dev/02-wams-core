package eu.isygoit.model.converter;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Protects the secret columns (key material, import token, wrapping key) with a master key that is not stored in
 * the database.
 * <p>
 * Stored format (self-describing): {@code 'K' 'M' 'E' 0x01 | idLength(1) | masterKeyId | iv(12) | AES-256-GCM(ciphertext+tag)};
 * the header (marker and master key id) is the authenticated data. A value without the marker is a legacy clear
 * value: it is returned unchanged when read and is encrypted the next time the row is written.
 * </p>
 * <p>
 * While no master key is configured ({@link #configure}) the protector is transparent, which keeps unit tests and
 * existing deployments working until the master key is provided.
 * </p>
 */
public final class KeyMaterialProtector {

    private static final byte[] MARKER = {0x4B, 0x4D, 0x45, 0x01};
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile String activeId;
    private static volatile Map<String, byte[]> masterKeys = Map.of();

    private KeyMaterialProtector() {
    }

    /**
     * Installs the master keys (id to 32-byte key) and the id used for new writes.
     */
    public static synchronized void configure(String active, Map<String, byte[]> keys) {
        if (active == null || keys == null || !keys.containsKey(active)) {
            throw new IllegalStateException("The active master key id is not among the configured master keys");
        }
        Map<String, byte[]> copy = new HashMap<>();
        keys.forEach((id, key) -> {
            if (key == null || key.length != 32) {
                throw new IllegalStateException("Master key '" + id + "' must be a 256-bit key");
            }
            if (id.getBytes(StandardCharsets.UTF_8).length > 255) {
                throw new IllegalStateException("Master key id is too long: " + id);
            }
            copy.put(id, key.clone());
        });
        masterKeys = Map.copyOf(copy);
        activeId = active;
    }

    /**
     * Removes the master keys (tests).
     */
    public static synchronized void reset() {
        masterKeys = Map.of();
        activeId = null;
    }

    public static boolean isConfigured() {
        return activeId != null;
    }

    public static boolean isProtected(byte[] stored) {
        if (stored == null || stored.length < MARKER.length) {
            return false;
        }
        for (int i = 0; i < MARKER.length; i++) {
            if (stored[i] != MARKER[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return the value to store: encrypted when a master key is configured, unchanged otherwise
     */
    public static byte[] protect(byte[] plain) {
        String id = activeId;
        if (plain == null || id == null) {
            return plain;
        }
        try {
            byte[] idBytes = id.getBytes(StandardCharsets.UTF_8);
            byte[] header = new byte[MARKER.length + 1 + idBytes.length];
            System.arraycopy(MARKER, 0, header, 0, MARKER.length);
            header[MARKER.length] = (byte) idBytes.length;
            System.arraycopy(idBytes, 0, header, MARKER.length + 1, idBytes.length);

            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(masterKeys.get(id), "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(header);
            byte[] encrypted = cipher.doFinal(plain);

            byte[] out = new byte[header.length + IV_LENGTH + encrypted.length];
            System.arraycopy(header, 0, out, 0, header.length);
            System.arraycopy(iv, 0, out, header.length, IV_LENGTH);
            System.arraycopy(encrypted, 0, out, header.length + IV_LENGTH, encrypted.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Key material protection failed", e);
        }
    }

    /**
     * @return the clear value: decrypted when the stored value carries the marker, unchanged (legacy) otherwise
     */
    public static byte[] unprotect(byte[] stored) {
        if (!isProtected(stored)) {
            return stored;
        }
        try {
            int idLen = stored[MARKER.length] & 0xFF;
            int headerLen = MARKER.length + 1 + idLen;
            if (stored.length < headerLen + IV_LENGTH + TAG_BITS / 8) {
                throw new IllegalStateException("Protected key material is truncated");
            }
            String id = new String(stored, MARKER.length + 1, idLen, StandardCharsets.UTF_8);
            byte[] key = masterKeys.get(id);
            if (key == null) {
                throw new IllegalStateException("Key material is protected with master key '" + id
                        + "' which is not configured (app.kms.master-key.keys)");
            }
            byte[] header = Arrays.copyOfRange(stored, 0, headerLen);
            byte[] iv = Arrays.copyOfRange(stored, headerLen, headerLen + IV_LENGTH);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(header);
            return cipher.doFinal(stored, headerLen + IV_LENGTH, stored.length - headerLen - IV_LENGTH);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Key material cannot be decrypted: wrong master key or corrupted data", e);
        }
    }
}

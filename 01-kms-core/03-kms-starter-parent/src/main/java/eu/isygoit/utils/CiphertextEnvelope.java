package eu.isygoit.utils;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

// CiphertextEnvelope.java (new class)
public class CiphertextEnvelope {
    private static final byte[] MAGIC = {0x4B, 0x4D, 0x53};
    private static final byte FORMAT_V2 = 0x02;

    // ---------------------------------------------------------------------
    //  Format v2: 0x4B 0x4D 0x53 | 0x02 | keyIdLen(2) | keyId | versionIdLen(2) | versionId | payload
    // ---------------------------------------------------------------------

    public static byte[] wrap(String versionId, byte[] ciphertext) {
        byte[] versionBytes = versionId.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[versionBytes.length + 1 + ciphertext.length];
        System.arraycopy(versionBytes, 0, result, 0, versionBytes.length);
        result[versionBytes.length] = 0; // separator
        System.arraycopy(ciphertext, 0, result, versionBytes.length + 1, ciphertext.length);
        return result;
    }

    public static String unwrapVersionId(byte[] wrapped) {
        // Find the first zero byte
        for (int i = 0; i < wrapped.length; i++) {
            if (wrapped[i] == 0) {
                return new String(wrapped, 0, i, StandardCharsets.UTF_8);
            }
        }
        return null; // no version -> legacy
    }

    public static byte[] wrapV2(String keyId, String versionId, byte[] payload) {
        byte[] k = keyId.getBytes(StandardCharsets.UTF_8);
        byte[] v = versionId.getBytes(StandardCharsets.UTF_8);
        if (k.length > 0xFFFF || v.length > 0xFFFF) {
            throw new IllegalArgumentException("Identifier too long for envelope");
        }
        byte[] out = new byte[MAGIC.length + 1 + 2 + k.length + 2 + v.length + payload.length];
        int pos = 0;
        System.arraycopy(MAGIC, 0, out, pos, MAGIC.length);
        pos += MAGIC.length;
        out[pos++] = FORMAT_V2;
        out[pos++] = (byte) (k.length >> 8);
        out[pos++] = (byte) k.length;
        System.arraycopy(k, 0, out, pos, k.length);
        pos += k.length;
        out[pos++] = (byte) (v.length >> 8);
        out[pos++] = (byte) v.length;
        System.arraycopy(v, 0, out, pos, v.length);
        pos += v.length;
        System.arraycopy(payload, 0, out, pos, payload.length);
        return out;
    }

    /**
     * Parses a v2 envelope. Returns null when the blob is not a structurally valid v2 envelope
     * (the caller then treats it as a legacy blob).
     */
    public static Parsed parseV2(byte[] wrapped) {
        if (wrapped == null || wrapped.length < MAGIC.length + 1 + 2 + 2) {
            return null;
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (wrapped[i] != MAGIC[i]) return null;
        }
        if (wrapped[MAGIC.length] != FORMAT_V2) return null;
        int pos = MAGIC.length + 1;
        int kLen = ((wrapped[pos] & 0xFF) << 8) | (wrapped[pos + 1] & 0xFF);
        pos += 2;
        if (kLen == 0 || pos + kLen + 2 > wrapped.length) return null;
        String keyId = new String(wrapped, pos, kLen, StandardCharsets.UTF_8);
        pos += kLen;
        int vLen = ((wrapped[pos] & 0xFF) << 8) | (wrapped[pos + 1] & 0xFF);
        pos += 2;
        if (vLen == 0 || pos + vLen > wrapped.length) return null;
        String versionId = new String(wrapped, pos, vLen, StandardCharsets.UTF_8);
        pos += vLen;
        return new Parsed(keyId, versionId, Arrays.copyOfRange(wrapped, pos, wrapped.length));
    }

    public static byte[] unwrapCiphertext(byte[] wrapped) {
        for (int i = 0; i < wrapped.length; i++) {
            if (wrapped[i] == 0) {
                byte[] ciphertext = new byte[wrapped.length - i - 1];
                System.arraycopy(wrapped, i + 1, ciphertext, 0, ciphertext.length);
                return ciphertext;
            }
        }
        return wrapped; // legacy
    }

    /**
     * Parsed v2 envelope.
     */
    public record Parsed(String keyId, String versionId, byte[] payload) {
    }
}
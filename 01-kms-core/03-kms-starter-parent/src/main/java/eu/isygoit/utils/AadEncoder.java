package eu.isygoit.utils;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Encodes the encryption context into AES-GCM additional authenticated data.
 * <ul>
 *   <li>legacy: sorted {@code k=v&k=v} (ambiguous: values may contain the separators), kept to read old ciphertexts;</li>
 *   <li>v2: tag byte, key id, version id and sorted pairs, every string length-prefixed (4 bytes), so that
 *       distinct (key, version, context) triples always give distinct AAD.</li>
 * </ul>
 */
public final class AadEncoder {

    private static final byte V2_TAG = 0x02;

    private AadEncoder() {
    }

    public static byte[] legacy(Map<String, String> ctx) {
        if (ctx == null || ctx.isEmpty()) return new byte[0];
        String s = ctx.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(java.util.stream.Collectors.joining("&"));
        return s.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] v2(Map<String, String> ctx, String keyId, String versionId) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(V2_TAG);
        writeString(out, keyId);
        writeString(out, versionId);
        int count = ctx == null ? 0 : ctx.size();
        out.writeBytes(ByteBuffer.allocate(4).putInt(count).array());
        if (ctx != null) {
            ctx.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(e -> {
                        writeString(out, e.getKey());
                        writeString(out, e.getValue());
                    });
        }
        return out.toByteArray();
    }

    private static void writeString(ByteArrayOutputStream out, String value) {
        byte[] b = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
        out.writeBytes(ByteBuffer.allocate(4).putInt(b.length).array());
        out.writeBytes(b);
    }
}

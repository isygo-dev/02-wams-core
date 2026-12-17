package eu.isygoit.dto;

/**
 * Size limits applied to the cryptographic API requests (aligned on AWS KMS: 4096 bytes of input per call;
 * larger data must be protected with data keys).
 * <p>
 * Lengths of Base64 fields are expressed in characters: ceil(bytes / 3) * 4.
 */
public final class KmsLimits {

    /**
     * Maximum length of a key identifier (column size).
     */
    public static final int MAX_KEY_ID_LENGTH = 255;

    /**
     * Maximum number of raw bytes accepted by encrypt / sign / MAC operations.
     */
    public static final int MAX_INPUT_BYTES = 4096;

    /**
     * Maximum Base64 length of an encrypt / sign / MAC input (4096 bytes).
     */
    public static final int MAX_INPUT_BASE64_LENGTH = 5464;

    /**
     * Maximum Base64 length of a ciphertext blob accepted by decrypt / re-encrypt (6144 bytes).
     */
    public static final int MAX_CIPHERTEXT_BASE64_LENGTH = 8192;

    /**
     * Maximum Base64 length of a signature (RSA 4096 = 512 bytes, with margin).
     */
    public static final int MAX_SIGNATURE_BASE64_LENGTH = 2048;

    /**
     * Maximum Base64 length of a MAC (HMAC-SHA-512 = 64 bytes, with margin).
     */
    public static final int MAX_MAC_BASE64_LENGTH = 512;

    /**
     * Maximum number of entries of an encryption context.
     */
    public static final int MAX_ENCRYPTION_CONTEXT_ENTRIES = 32;

    /**
     * Maximum number of random bytes returned by a single generateRandom call.
     */
    public static final int MAX_RANDOM_BYTES = 1024;

    /**
     * Default maximum number of tags per key (configurable with app.kms.limits.max-tags-per-key).
     */
    public static final int MAX_TAGS_PER_KEY = 50;

    /**
     * Maximum length of a tag key.
     */
    public static final int MAX_TAG_KEY_LENGTH = 128;

    /**
     * Maximum length of a tag value.
     */
    public static final int MAX_TAG_VALUE_LENGTH = 256;

    private KmsLimits() {
    }
}

package eu.isygoit.dto.data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.util.StringUtils;

/**
 * Options for signing a temporary object URL.
 */
@Data
@NoArgsConstructor
public class PresignedUrlRequestDto {

    public static final long DEFAULT_EXPIRATION_SECONDS = 7_200L;
    public static final long MAX_EXPIRATION_SECONDS = 604_800L;

    @NotNull
    private PresignedUrlMethod method = PresignedUrlMethod.GET;

    @Min(1)
    @Max(MAX_EXPIRATION_SECONDS)
    private Long expirationSeconds;

    private String versionId;
    private String contentType;
    private String responseContentType;
    private String responseContentDisposition;

    public long validateAndGetExpirationSeconds() {
        return validateAndGetExpirationSeconds(DEFAULT_EXPIRATION_SECONDS, MAX_EXPIRATION_SECONDS);
    }

    public long validateAndGetExpirationSeconds(long defaultExpirationSeconds, long maximumExpirationSeconds) {
        if (method == null) {
            throw new IllegalArgumentException("Presigned URL method cannot be null");
        }
        long resolvedExpirationSeconds = expirationSeconds == null
                ? defaultExpirationSeconds : expirationSeconds;
        if (defaultExpirationSeconds < 1 || maximumExpirationSeconds < defaultExpirationSeconds
                || maximumExpirationSeconds > MAX_EXPIRATION_SECONDS) {
            throw new IllegalStateException("Presigned URL expiration defaults are outside the supported range");
        }
        if (resolvedExpirationSeconds < 1 || resolvedExpirationSeconds > maximumExpirationSeconds) {
            throw new IllegalArgumentException("Presigned URL expiration must be between 1 and "
                    + maximumExpirationSeconds + " seconds");
        }
        if (method != PresignedUrlMethod.PUT && StringUtils.hasText(contentType)) {
            throw new IllegalArgumentException("Content type is only valid for presigned PUT URLs");
        }
        if (method != PresignedUrlMethod.GET
                && (StringUtils.hasText(responseContentType)
                || StringUtils.hasText(responseContentDisposition))) {
            throw new IllegalArgumentException("Response overrides are only valid for presigned GET URLs");
        }
        if (method == PresignedUrlMethod.PUT && StringUtils.hasText(versionId)) {
            throw new IllegalArgumentException("A version ID cannot be specified for presigned PUT URLs");
        }
        validateHeaderValue("contentType", contentType);
        validateHeaderValue("responseContentType", responseContentType);
        validateHeaderValue("responseContentDisposition", responseContentDisposition);
        return resolvedExpirationSeconds;
    }

    public boolean isLegacyDownloadRequest() {
        return method == PresignedUrlMethod.GET
                && (expirationSeconds == null || expirationSeconds == DEFAULT_EXPIRATION_SECONDS)
                && !StringUtils.hasText(versionId)
                && !StringUtils.hasText(contentType)
                && !StringUtils.hasText(responseContentType)
                && !StringUtils.hasText(responseContentDisposition);
    }

    public boolean isLegacyDownloadRequest(long configuredDefaultExpirationSeconds) {
        return method == PresignedUrlMethod.GET
                && (expirationSeconds == null || expirationSeconds == configuredDefaultExpirationSeconds)
                && !StringUtils.hasText(versionId)
                && !StringUtils.hasText(contentType)
                && !StringUtils.hasText(responseContentType)
                && !StringUtils.hasText(responseContentDisposition);
    }

    private void validateHeaderValue(String name, String value) {
        if (value != null && value.chars().anyMatch(character -> character < 0x20 || character == 0x7f)) {
            throw new IllegalArgumentException(name + " cannot contain control characters");
        }
    }
}

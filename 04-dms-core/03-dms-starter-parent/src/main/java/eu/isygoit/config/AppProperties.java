package eu.isygoit.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The type App properties.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties extends ComAppProperties {

    @Value("${app.dms.local-storage}")
    private Boolean localStorageActive;
    @Value("${app.dms.no-duplicate}")
    private Boolean doNotDuplicate;

    @Value("${app.dms.presigned-url.enabled:false}")
    private boolean presignedUrlEnabled;

    @Value("${app.dms.presigned-url.expiration-seconds:7200}")
    private long presignedUrlExpirationSeconds;

    @Value("${app.dms.presigned-upload.enabled:false}")
    private boolean presignedUploadEnabled;

    @Value("${app.dms.presigned-upload.expiration-seconds:900}")
    private long presignedUploadExpirationSeconds;

    @Value("${app.dms.presigned-upload.session-expiration-seconds:1800}")
    private long presignedUploadSessionExpirationSeconds;

    @Value("${app.dms.presigned-upload.multipart-threshold-bytes:52428800}")
    private long presignedUploadMultipartThresholdBytes;

    @Value("${app.dms.presigned-upload.multipart-part-size-bytes:10485760}")
    private long presignedUploadMultipartPartSizeBytes;

    @Value("${app.dms.presigned-upload.max-file-size-bytes:5368709120}")
    private long presignedUploadMaxFileSizeBytes;

    /**
     * When true, the application refuses to start if a security-critical setting is missing or still has its
     * well-known default value (internal HMAC key, JWT secret). Default false only logs warnings.
     */
    @Value("${app.security.fail-fast:false}")
    private boolean securityFailFast;

    @Value("${app.security.strict-perimeter:false}")
    private boolean securityStrictPerimeter;

    /**
     * Swagger / OpenAPI routes are left open only when this is true (used in strict perimeter mode only).
     */
    @Value("${app.security.expose-api-docs:false}")
    private boolean securityExposeApiDocs;

    /**
     * Comma separated list of allowed CORS origins. Default "*" keeps the legacy behavior.
     */
    @Value("${app.cors.allowed-origins:*}")
    private String corsAllowedOrigins = "*";

    @Value("${app.cors.allowed-methods:*}")
    private String corsAllowedMethods = "*";

    @Value("${app.cors.allowed-headers:*}")
    private String corsAllowedHeaders = "*";

    /**
     * Comma separated list of extra routes open to everyone in strict perimeter mode (health probes...).
     */
    @Value("${app.security.public-paths:}")
    private String securityPublicPaths = "";
}

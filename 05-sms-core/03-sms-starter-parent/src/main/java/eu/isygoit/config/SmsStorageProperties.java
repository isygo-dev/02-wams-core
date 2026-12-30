package eu.isygoit.config;

import eu.isygoit.enums.IEnumStorage;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Runtime defaults for SMS storage providers. Tenant credentials and endpoints remain in StorageConfig.
 */
@Data
@Component
@ConfigurationProperties(prefix = "sms.storage")
public class SmsStorageProperties {

    private PresignedUrl presignedUrl = new PresignedUrl();
    private Providers providers = new Providers();

    @Data
    public static class PresignedUrl {
        private Duration defaultExpiration = Duration.ofHours(2);
        private Duration maximumExpiration = Duration.ofDays(7);
    }

    @Data
    public static class Providers {
        private Gcs gcs = new Gcs();
        private S3 s3 = new S3();
        private AmazonS3 amazonS3 = new AmazonS3();
        private IbmCos ibmCos = new IbmCos();
        private S3 aiStor = new S3();
        private S3 ceph = new S3();
        private S3 garage = new S3();
        private S3 seaweedFs = new S3();
        private AzureBlob azureBlob = new AzureBlob();
        private AzureStack azureStack = new AzureStack();

        public S3 getS3Defaults(IEnumStorage.Types type) {
            if (type == IEnumStorage.Types.AMAZON_S3) {
                return amazonS3;
            }
            if (type == IEnumStorage.Types.IBM_COS) {
                return ibmCos;
            }
            if (type == IEnumStorage.Types.AISTOR) {
                return aiStor;
            }
            if (type == IEnumStorage.Types.CEPH) {
                return ceph;
            }
            if (type == IEnumStorage.Types.GARAGE) {
                return garage;
            }
            if (type == IEnumStorage.Types.SEAWEEDFS) {
                return seaweedFs;
            }
            return s3;
        }
    }

    @Data
    public static class Gcs {
        private String endpoint = "https://storage.googleapis.com";
        private String defaultRegion = "US";
    }

    @Data
    public static class S3 {
        private String endpoint;
        private String defaultRegion = "us-east-1";
        private Boolean forcePathStyle = true;
    }

    @Data
    public static class AmazonS3 extends S3 {
    }

    @Data
    public static class IbmCos extends S3 {
        private String defaultRegion = "us-south";
    }

    @Data
    public static class AzureBlob {
        private String endpoint;
        private String apiVersion;
    }

    @Data
    public static class AzureStack {
        private String endpoint;
        private String apiVersion;
    }

    public long getDefaultExpirationSeconds() {
        long defaultExpiration = validateDuration(
                presignedUrl.getDefaultExpiration(), "default presigned URL expiration");
        long maximumExpiration = maximumExpirationSeconds();
        if (defaultExpiration > maximumExpiration) {
            throw new IllegalStateException("Default presigned URL expiration cannot exceed its configured maximum");
        }
        return defaultExpiration;
    }

    public long getMaximumExpirationSeconds() {
        long maximumExpiration = maximumExpirationSeconds();
        long defaultExpiration = validateDuration(
                presignedUrl.getDefaultExpiration(), "default presigned URL expiration");
        if (defaultExpiration > maximumExpiration) {
            throw new IllegalStateException("Default presigned URL expiration cannot exceed its configured maximum");
        }
        return maximumExpiration;
    }

    private long maximumExpirationSeconds() {
        long maximum = validateDuration(presignedUrl.getMaximumExpiration(), "maximum presigned URL expiration");
        if (maximum > 604_800L) {
            throw new IllegalStateException("Maximum presigned URL expiration cannot exceed 604800 seconds");
        }
        return maximum;
    }

    private long validateDuration(Duration duration, String propertyName) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalStateException("SMS " + propertyName + " must be positive");
        }
        try {
            return duration.toSeconds();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("SMS " + propertyName + " is too large", e);
        }
    }
}

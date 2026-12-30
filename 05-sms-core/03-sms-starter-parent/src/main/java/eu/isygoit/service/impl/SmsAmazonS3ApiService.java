package eu.isygoit.service.impl;

import eu.isygoit.s3.api.impl.S3BucketApiService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Map;

/**
 * SMS-scoped Amazon S3 API service backed by the shared AWS SDK implementation.
 */
@Service("smsAmazonS3ApiService")
public class SmsAmazonS3ApiService extends S3BucketApiService {

    public SmsAmazonS3ApiService(@Qualifier("s3ClientMap") Map<String, S3Client> s3ClientMap) {
        super(s3ClientMap);
    }
}

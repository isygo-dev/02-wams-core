package eu.isygoit.service.impl;

import eu.isygoit.s3.api.impl.S3BucketApiService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Map;

/**
 * SMS-scoped IBM COS API service using its S3-compatible endpoint.
 */
@Service("smsIbmCosApiService")
public class SmsIbmCosApiService extends S3BucketApiService {

    public SmsIbmCosApiService(@Qualifier("s3ClientMap") Map<String, S3Client> s3ClientMap) {
        super(s3ClientMap);
    }
}

package eu.isygoit.service.impl;

import eu.isygoit.service.ISeaweedFSApiService;
import eu.isygoit.s3.api.impl.S3BucketApiService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Map;

/**
 * SMS-scoped API service for SeaweedFS, using the shared S3 implementation.
 */
@Service
public class SmsSeaweedFSApiService extends S3BucketApiService implements ISeaweedFSApiService {

    public SmsSeaweedFSApiService(@Qualifier("s3ClientMap") Map<String, S3Client> s3ClientMap) {
        super(s3ClientMap);
    }
}

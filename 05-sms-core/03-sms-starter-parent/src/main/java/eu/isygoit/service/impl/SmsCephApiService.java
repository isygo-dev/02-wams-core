package eu.isygoit.service.impl;

import eu.isygoit.s3.api.impl.S3BucketApiService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Map;

/**
 * SMS-scoped Ceph RGW API service using the shared S3 implementation.
 */
@Service
public class SmsCephApiService extends S3BucketApiService {

    public SmsCephApiService(@Qualifier("s3ClientMap") Map<String, S3Client> s3ClientMap) {
        super(s3ClientMap);
    }
}

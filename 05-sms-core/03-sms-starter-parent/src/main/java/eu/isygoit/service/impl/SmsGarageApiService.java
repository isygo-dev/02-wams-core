package eu.isygoit.service.impl;

import eu.isygoit.s3.api.impl.GarageApiService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Map;

/**
 * SMS-scoped Garage API backed by the shared S3-compatible implementation.
 */
@Service
public class SmsGarageApiService extends GarageApiService {

    public SmsGarageApiService(@Qualifier("s3ClientMap") Map<String, S3Client> s3ClientMap) {
        super(s3ClientMap);
    }
}

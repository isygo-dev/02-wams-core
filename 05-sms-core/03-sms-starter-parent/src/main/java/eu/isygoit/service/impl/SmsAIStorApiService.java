package eu.isygoit.service.impl;


import eu.isygoit.s3.api.impl.AIStorApiService;
import eu.isygoit.service.ISmsAIStorApiService;
import io.minio.MinioClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;


/**
 * Binds the shared S3 client implementation to the SMS AIStor integration.
 */
@Slf4j
@Service
@Transactional
public class SmsAIStorApiService extends AIStorApiService implements ISmsAIStorApiService {

    public SmsAIStorApiService(Map<String, MinioClient> s3SdkClientMap) {
        super(s3SdkClientMap);
    }
}

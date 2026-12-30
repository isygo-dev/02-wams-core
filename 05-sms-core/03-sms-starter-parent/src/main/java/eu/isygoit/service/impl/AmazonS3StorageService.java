package eu.isygoit.service.impl;

import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.config.SmsStorageProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for Amazon S3.
 */
@Service("AmazonS3StorageService")
@Transactional
public class AmazonS3StorageService extends S3CompatibleStorageService {

    public AmazonS3StorageService(SmsAmazonS3ApiService amazonS3ApiService,
                                  S3ConfigMapper s3ConfigMapper,
                                  FileStorageMapper fileStorageMapper,
                                  SmsStorageProperties storageProperties) {
        super(amazonS3ApiService, s3ConfigMapper, fileStorageMapper, storageProperties);
    }
}

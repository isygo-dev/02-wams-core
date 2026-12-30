package eu.isygoit.service.impl;

import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.config.SmsStorageProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for IBM Cloud Object Storage using its S3-compatible API.
 */
@Service("IBMCOSStorageService")
@Transactional
public class IBMCOSStorageService extends S3CompatibleStorageService {

    public IBMCOSStorageService(SmsIbmCosApiService ibmCosApiService,
                                S3ConfigMapper s3ConfigMapper,
                                FileStorageMapper fileStorageMapper,
                                SmsStorageProperties storageProperties) {
        super(ibmCosApiService, s3ConfigMapper, fileStorageMapper, storageProperties);
    }
}

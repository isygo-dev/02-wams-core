package eu.isygoit.service.impl;

import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for Ceph RGW through its S3-compatible API.
 */
@Service("CephStorageService")
@Transactional
public class CephStorageService extends S3CompatibleStorageService {

    public CephStorageService(SmsCephApiService cephApiService,
                              S3ConfigMapper s3ConfigMapper,
                              FileStorageMapper fileStorageMapper,
                              SmsStorageProperties storageProperties) {
        super(cephApiService, s3ConfigMapper, fileStorageMapper, storageProperties);
    }
}

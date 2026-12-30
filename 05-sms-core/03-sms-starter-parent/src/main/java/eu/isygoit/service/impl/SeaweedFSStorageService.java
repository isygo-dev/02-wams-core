package eu.isygoit.service.impl;

import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.service.ISeaweedFSApiService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for SeaweedFS.
 */
@Service("SeaweedFSStorageService")
@Transactional
public class SeaweedFSStorageService extends S3CompatibleStorageService {

    @Autowired
    public SeaweedFSStorageService(ISeaweedFSApiService seaweedFSApiService,
                                  S3ConfigMapper s3ConfigMapper,
                                  FileStorageMapper fileStorageMapper,
                                  SmsStorageProperties storageProperties) {
        super(seaweedFSApiService, s3ConfigMapper, fileStorageMapper, storageProperties);
    }
}

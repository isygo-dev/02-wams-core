package eu.isygoit.service.impl;

import eu.isygoit.mapper.FileStorageMapper;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.s3.api.IGarageApiService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for Garage.
 */
@Service("GarageStorageService")
@Transactional
public class GarageStorageService extends S3CompatibleStorageService {

    @Autowired
    public GarageStorageService(IGarageApiService garageApiService,
                                S3ConfigMapper s3ConfigMapper,
                                FileStorageMapper fileStorageMapper,
                                SmsStorageProperties storageProperties) {
        super(garageApiService, s3ConfigMapper, fileStorageMapper, storageProperties);
    }
}

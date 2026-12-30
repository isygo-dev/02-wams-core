package eu.isygoit.service.impl;

import eu.isygoit.annotation.InjectRepository;
import eu.isygoit.com.rest.service.tenancy.CrudTenantService;
import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.exception.StorageConfigNotFoundException;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.repository.StorageConfigRepository;
import eu.isygoit.service.ISmsAIStorApiService;
import eu.isygoit.service.IStorageConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * The type Storage config service.
 */
@Service
@Transactional
@InjectRepository(value = StorageConfigRepository.class)
public class StorageConfigService extends CrudTenantService<Long, StorageConfig, StorageConfigRepository> implements IStorageConfigService {

    @Autowired
    private StorageConfigRepository storageConfigRepository;
    @Autowired
    private ISmsAIStorApiService aiStorApiService;

    @Autowired
    private S3ConfigMapper s3ConfigMapper;

    @Override
    public StorageConfig findByTenantIgnoreCase(String tenant) {
        Optional<StorageConfig> optional = storageConfigRepository.findFirstByTenantIgnoreCase(tenant);
        if (!optional.isPresent()) {
            optional = storageConfigRepository.findFirstByTenantIgnoreCase(TenantConstants.DEFAULT_TENANT_NAME);
        }

        if (optional.isPresent()) {
            return optional.get();
        } else {
            throw new StorageConfigNotFoundException("for tenant: " + tenant);
        }
    }

    @Override
    public StorageConfig afterUpdate(String senderTenant, StorageConfig storageConfig) {
        switch (storageConfig.getType()) {
            case AI_STOR_STORAGE: {
                aiStorApiService.updateConnection(s3ConfigMapper.entityToDto(storageConfig));
            }
            break;
            case CEPH_STORAGE: {
                //aiStorApiService.updateConnection(storageConfig);
            }
            break;
            case LAKEFS_STORAGE: {
                //aiStorApiService.updateConnection(storageConfig);
            }
            break;
            case OPENIO_STORAGE: {
                //aiStorApiService.updateConnection(storageConfig);
            }
            break;
        }
        return super.afterUpdate(senderTenant, storageConfig);
    }
}

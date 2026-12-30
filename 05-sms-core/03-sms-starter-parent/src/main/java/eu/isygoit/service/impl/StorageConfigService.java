package eu.isygoit.service.impl;

import eu.isygoit.annotation.InjectRepository;
import eu.isygoit.com.rest.service.tenancy.CrudTenantService;
import eu.isygoit.constants.TenantConstants;
import eu.isygoit.dto.exception.StorageConfigNotFoundException;
import eu.isygoit.enums.IEnumStorage;
import eu.isygoit.mapper.S3ConfigMapper;
import eu.isygoit.model.StorageConfig;
import eu.isygoit.repository.StorageConfigRepository;
import eu.isygoit.service.ISmsAIStorApiService;
import eu.isygoit.s3.api.IGarageApiService;
import eu.isygoit.service.ISeaweedFSApiService;
import eu.isygoit.service.IStorageConfigService;
import eu.isygoit.config.SmsStorageProperties;
import eu.isygoit.s3.config.S3Config;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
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
    private IGarageApiService garageApiService;
    @Autowired
    private ISeaweedFSApiService seaweedFSApiService;
    @Autowired
    private SmsCephApiService cephApiService;
    @Autowired
    private SmsAmazonS3ApiService amazonS3ApiService;
    @Autowired
    private SmsIbmCosApiService ibmCosApiService;
    @Autowired
    private GcsApiService gcsApiService;
    @Autowired
    private AzureBlobApiService azureBlobApiService;
    @Autowired
    private SmsStorageProperties storageProperties;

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
    public StorageConfig beforeUpdate(String senderTenant, StorageConfig storageConfig) {
        if (!StringUtils.hasText(storageConfig.getPassword())) {
            StorageConfig existing = storageConfigRepository.findById(storageConfig.getId())
                    .orElseThrow(() -> new StorageConfigNotFoundException("with id: " + storageConfig.getId()));
            storageConfig.setPassword(existing.getPassword());
        }
        return super.beforeUpdate(senderTenant, storageConfig);
    }

    @Override
    public StorageConfig afterUpdate(String senderTenant, StorageConfig storageConfig) {
        amazonS3ApiService.removeConnectionsForTenant(storageConfig.getTenant());
        if (storageConfig.getType() != IEnumStorage.Types.GCS) {
            gcsApiService.removeConnection(storageConfig.getTenant());
        }
        if (storageConfig.getType() != IEnumStorage.Types.AZURE_BLOB
                && storageConfig.getType() != IEnumStorage.Types.AZURE_STACK) {
            azureBlobApiService.removeConnection(storageConfig.getTenant());
        }
        switch (storageConfig.getType()) {
            case AISTOR: {
                aiStorApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case CEPH: {
                cephApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case GARAGE: {
                garageApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case SEAWEEDFS: {
                seaweedFSApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case GCS: {
                gcsApiService.updateConnection(storageConfig);
            }
            break;
            case AMAZON_S3: {
                amazonS3ApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case IBM_COS: {
                ibmCosApiService.updateConnection(toS3Config(storageConfig));
            }
            break;
            case AZURE_BLOB:
            case AZURE_STACK: {
                azureBlobApiService.updateConnection(storageConfig);
            }
            break;
        }
        return super.afterUpdate(senderTenant, storageConfig);
    }

    @Override
    public void afterDelete(String senderTenant, List<StorageConfig> storageConfigs) {
        storageConfigs.forEach(storageConfig ->
                amazonS3ApiService.removeConnectionsForTenant(storageConfig.getTenant()));
        storageConfigs.stream()
                .filter(storageConfig -> storageConfig.getType()
                        == IEnumStorage.Types.GCS)
                .forEach(storageConfig -> gcsApiService.removeConnection(storageConfig.getTenant()));
        storageConfigs.stream()
                .filter(storageConfig -> storageConfig.getType() == IEnumStorage.Types.AZURE_BLOB
                        || storageConfig.getType() == IEnumStorage.Types.AZURE_STACK)
                .forEach(storageConfig -> azureBlobApiService.removeConnection(storageConfig.getTenant()));
        super.afterDelete(senderTenant, storageConfigs);
    }

    private S3Config toS3Config(StorageConfig config) {
        S3Config s3Config = s3ConfigMapper.entityToDto(config);
        SmsStorageProperties.S3 defaults = storageProperties.getProviders().getS3Defaults(config.getType());
        if (!StringUtils.hasText(s3Config.getUrl())) {
            s3Config.setUrl(defaults.getEndpoint());
        }
        s3Config.setDefaultRegion(defaults.getDefaultRegion());
        s3Config.setForcePathStyle(defaults.getForcePathStyle());
        return s3Config;
    }
}

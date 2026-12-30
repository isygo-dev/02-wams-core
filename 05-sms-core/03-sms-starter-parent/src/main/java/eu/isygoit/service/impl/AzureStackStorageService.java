package eu.isygoit.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SMS adapter for Azure Stack Hub Blob Storage.
 */
@Service("AzureStackStorageService")
@Transactional
public class AzureStackStorageService extends AzureBlobStorageService {

    public AzureStackStorageService(AzureBlobApiService azureBlobApiService) {
        super(azureBlobApiService);
    }
}

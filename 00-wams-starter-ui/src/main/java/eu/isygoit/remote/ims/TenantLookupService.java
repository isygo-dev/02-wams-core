package eu.isygoit.remote.ims;

import eu.isygoit.api.TenantServiceApi;
import eu.isygoit.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;

/**
 * IMS tenants, as needed by the tenant selector of the dialogs.
 */
@FeignClient(configuration = FeignConfig.class, name = "identity-service", contextId = "tenant-lookup", path = "/api/v1/private/tenant")
public interface TenantLookupService extends TenantServiceApi {
}

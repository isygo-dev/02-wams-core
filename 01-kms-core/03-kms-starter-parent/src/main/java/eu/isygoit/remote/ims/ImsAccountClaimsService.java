package eu.isygoit.remote.ims;

import eu.isygoit.api.AccountClaimsServiceApi;
import eu.isygoit.config.ImsServiceAuthFeignConfig;
import org.springframework.cloud.openfeign.FeignClient;

/**
 * The interface Ims account claims service.
 */
@FeignClient(configuration = ImsServiceAuthFeignConfig.class, name = "identity-service", contextId = "ims-account-claims", path = "/api/v1/private/account")
public interface ImsAccountClaimsService extends AccountClaimsServiceApi {

}

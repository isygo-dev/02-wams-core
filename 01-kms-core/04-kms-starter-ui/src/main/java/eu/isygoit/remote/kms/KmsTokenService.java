package eu.isygoit.remote.kms;


import eu.isygoit.config.FeignConfig;
import eu.isygoit.jwt.interceptor.KmsBuilderKeyFeignConfig;
import eu.isygoit.service.TokenServiceApi;
import org.springframework.cloud.openfeign.FeignClient;

/**
 * The interface Kms token service.
 */
@FeignClient(configuration = {FeignConfig.class, KmsBuilderKeyFeignConfig.class}, name = "key-service", contextId = "kms-token", path = "/api/v1/private/token")
public interface KmsTokenService extends TokenServiceApi {

}

package eu.isygoit.remote.kms;

import eu.isygoit.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.Map;

/**
 * Service-managed keys (alias/wams/&lt;service&gt;): returns the key of the service, creating it on first use. The server
 * must have app.kms.service-keys.enabled=true.
 */
@FeignClient(configuration = FeignConfig.class, name = "key-service", contextId = "kms-service-keys", path = "/api/v1/private/kms/service-keys")
public interface KmsServiceKeyService {

    @PostMapping("/{service}")
    ResponseEntity<Map<String, String>> getOrCreate(@PathVariable("service") String service);
}

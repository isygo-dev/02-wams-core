package eu.isygoit.remote.kms;

import eu.isygoit.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.Map;

/**
 * Quota usage of the tenant (tenant administrators).
 */
@FeignClient(configuration = FeignConfig.class, name = "key-service", contextId = "kms-quota", path = "/api/v1/private/kms/quota")
public interface KmsQuotaService {

    @GetMapping
    ResponseEntity<Map<String, Object>> usage();
}

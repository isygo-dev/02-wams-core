package eu.isygoit.remote.kms;

import eu.isygoit.config.FeignConfig;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;
import java.util.Map;

/**
 * The error codes of the KMS API with their meaning and how to fix them.
 */
@FeignClient(configuration = FeignConfig.class, name = "key-service", contextId = "kms-errors", path = "/api/v1/private/kms/errors")
public interface KmsErrorCatalogService {

    @GetMapping
    ResponseEntity<List<Map<String, Object>>> catalog();
}

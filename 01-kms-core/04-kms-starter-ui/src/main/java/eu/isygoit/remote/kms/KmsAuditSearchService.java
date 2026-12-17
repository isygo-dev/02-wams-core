package eu.isygoit.remote.kms;

import eu.isygoit.config.FeignConfig;
import eu.isygoit.dto.KmsDtos;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Audit search and export (tenant administrators): filter by key, action, principal and time range.
 */
@FeignClient(configuration = FeignConfig.class, name = "key-service", contextId = "kms-audit-search", path = "/api/v1/private/kms/audit")
public interface KmsAuditSearchService {

    @GetMapping
    ResponseEntity<KmsDtos.AuditPageResponse> search(@RequestParam(value = "keyId", required = false) String keyId,
                                                      @RequestParam(value = "action", required = false) String action,
                                                      @RequestParam(value = "principal", required = false) String principal,
                                                      @RequestParam(value = "from", required = false) String from,
                                                      @RequestParam(value = "to", required = false) String to,
                                                      @RequestParam(value = "page", defaultValue = "0") int page,
                                                      @RequestParam(value = "size", defaultValue = "100") int size);
}

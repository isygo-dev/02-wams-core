package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.exception.handler.KmsExceptionHandler;
import eu.isygoit.repository.KmsAliasRepository;
import eu.isygoit.repository.KmsKeyGrantRepository;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.service.impl.TenantQuotaService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Quota usage of the caller tenant (US-KMS-050), reserved to tenant administrators. A limit of 0 means unlimited.
 */
@Slf4j
@RestController
@InjectExceptionHandler(KmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/kms/quota")
@Tag(name = "KMS Quota", description = "Quota usage of the tenant")
public class QuotaController extends ControllerUtils {

    @Value("${app.kms.quota.max-keys:0}")
    private int maxKeys = 0;

    @Value("${app.kms.quota.max-aliases:0}")
    private int maxAliases = 0;

    @Value("${app.kms.quota.max-grants-per-key:0}")
    private int maxGrantsPerKey = 0;

    @Autowired
    private KmsKeyRepository kmsKeyRepository;
    @Autowired
    private KmsAliasRepository kmsAliasRepository;
    @Autowired
    private KmsKeyGrantRepository kmsKeyGrantRepository;
    @Autowired
    private TenantQuotaService tenantQuotaService;

    @GetMapping
    public ResponseEntity<Map<String, Object>> usage() {
        try {
            var context = requestContextService().getCurrentContext();
            if (!Boolean.TRUE.equals(context.getIsAdmin())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
            String tenant = context.getSenderTenant();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("keys", entry(kmsKeyRepository.countByTenant(tenant), tenantQuotaService.limit(tenant, "max-keys", maxKeys)));
            body.put("aliases", entry(kmsAliasRepository.countByTenant(tenant), tenantQuotaService.limit(tenant, "max-aliases", maxAliases)));
            body.put("grants", entry(kmsKeyGrantRepository.countByTenant(tenant), 0));
            body.put("maxGrantsPerKey", tenantQuotaService.limit(tenant, "max-grants-per-key", maxGrantsPerKey));
            return ResponseFactory.responseOk(body);
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    private Map<String, Object> entry(long used, int limit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("used", used);
        m.put("limit", limit);
        return m;
    }
}

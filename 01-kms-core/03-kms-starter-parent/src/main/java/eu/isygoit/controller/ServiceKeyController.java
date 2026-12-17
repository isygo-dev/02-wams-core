package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.exception.FeatureNotEnabledException;
import eu.isygoit.exception.handler.KmsExceptionHandler;
import eu.isygoit.service.IKeyManagementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Service-managed keys (US-KMS-049): a WAMS service obtains (creating it on first use) the default key
 * alias/wams/&lt;service&gt; of its tenant. Disabled by default (app.kms.service-keys.enabled); the caller must be the
 * service principal "svc:&lt;service&gt;" or a tenant administrator.
 */
@Slf4j
@RestController
@InjectExceptionHandler(KmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/kms/service-keys")
@Tag(name = "KMS Service keys", description = "Platform-managed keys of the WAMS services")
public class ServiceKeyController extends ControllerUtils {

    @Value("${app.kms.service-keys.enabled:false}")
    private boolean enabled = false;

    @Autowired
    private IKeyManagementService keyManagementService;

    @PostMapping("/{service}")
    public ResponseEntity<Map<String, String>> getOrCreate(@PathVariable("service") String service) {
        try {
            if (!enabled) {
                throw new FeatureNotEnabledException("Service-managed keys are disabled (app.kms.service-keys.enabled)");
            }
            var context = requestContextService().getCurrentContext();
            boolean owner = ("svc:" + service).equals(context.getSenderUser());
            if (!owner && !Boolean.TRUE.equals(context.getIsAdmin())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
            String keyId = keyManagementService.getOrCreateServiceKey(context.getSenderTenant(), service);
            return ResponseFactory.responseOk(Map.of("keyId", keyId, "alias", "alias/wams/" + service));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }
}

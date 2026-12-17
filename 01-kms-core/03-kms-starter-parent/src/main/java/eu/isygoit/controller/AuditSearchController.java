package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.dto.KmsDtos.AuditPageResponse;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.exception.handler.KmsExceptionHandler;
import eu.isygoit.service.IAuditService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * Audit search and export (US-KMS-051): filter by key, action, principal and time range, paginated JSON.
 * Reserved to tenant administrators.
 */
@Slf4j
@RestController
@InjectExceptionHandler(KmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/kms/audit")
@Tag(name = "KMS Audit", description = "Search and export of the audit trail")
public class AuditSearchController extends ControllerUtils {

    @Autowired
    private IAuditService auditService;

    @GetMapping
    public ResponseEntity<AuditPageResponse> search(
            @RequestParam(value = "keyId", required = false) String keyId,
            @RequestParam(value = "action", required = false) IKmsActionType.Types action,
            @RequestParam(value = "principal", required = false) String principal,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "100") int size) {
        try {
            var context = requestContextService().getCurrentContext();
            if (!Boolean.TRUE.equals(context.getIsAdmin())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            }
            return ResponseFactory.responseOk(auditService.searchAuditLogs(
                    context.getSenderTenant(), keyId, action, principal, from, to, page, size));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }
}

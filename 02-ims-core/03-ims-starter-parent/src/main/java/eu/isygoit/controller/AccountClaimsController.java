package eu.isygoit.controller;

import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.api.AccountClaimsServiceApi;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.constants.CtrlConstants;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.dto.response.AccountClaimsDto;
import eu.isygoit.exception.handler.ImsExceptionHandler;
import eu.isygoit.jwt.interceptor.InternalApiKeys;
import eu.isygoit.service.IAccountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The type Account claims controller.
 * <p>
 * The route is not checked by the JWT filter (see JwtAuthFilter): this controller requires the key of its API,
 * so that the claims of an account are only readable by a trusted service (key-service).
 */
@Slf4j
@Validated
@RestController
@InjectExceptionHandler(ImsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/account")
public class AccountClaimsController extends ControllerUtils implements AccountClaimsServiceApi {

    @Autowired
    private IAccountService accountService;

    @Autowired
    private InternalApiKeys internalApiKeys;

    @Override
    public ResponseEntity<AccountClaimsDto> getClaims(String tenant, String userName) {
        if (!isServiceCall()) {
            log.warn("Account claims of {}@{} refused: caller is not a trusted service", userName, tenant);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        try {
            return ResponseFactory.responseOk(accountService.getClaims(tenant, userName));
        } catch (Throwable e) {
            log.error(CtrlConstants.ERROR_API_EXCEPTION, e);
            return getBackExceptionResponse(e);
        }
    }

    private boolean isServiceCall() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet)) {
            return false;
        }
        return internalApiKeys.accepts(servlet.getRequest().getRequestURI(),
                servlet.getRequest().getHeader(InternalApiKeys.HEADER));
    }
}

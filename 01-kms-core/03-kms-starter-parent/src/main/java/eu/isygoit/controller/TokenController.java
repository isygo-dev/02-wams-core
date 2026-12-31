package eu.isygoit.controller;

import eu.isygoit.jwt.interceptor.KmsBuilderKeyInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import eu.isygoit.annotation.InjectExceptionHandler;
import eu.isygoit.com.rest.controller.ResponseFactory;
import eu.isygoit.com.rest.controller.impl.ControllerUtils;
import eu.isygoit.dto.common.TokenRequestDto;
import eu.isygoit.dto.common.TokenResponseDto;
import eu.isygoit.enums.IEnumToken;
import eu.isygoit.exception.handler.KmsExceptionHandler;
import eu.isygoit.service.ITokenBuilderService;
import eu.isygoit.service.TokenServiceApi;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;


/**
 * The type Token controller.
 */
@Slf4j
@Validated
@Tag(name = "Token", description = "Endpoints for managing tokens")
@RestController
@InjectExceptionHandler(KmsExceptionHandler.class)
@RequestMapping(path = "/api/v1/private/token")
public class TokenController extends ControllerUtils implements TokenServiceApi {

    @Autowired
    private ITokenBuilderService tokenService;

    /**
     * Key a service must present to build a token. No default: when empty, no token can be built through this API.
     */
    @Value("${app.security.internal.token-builder-key:}")
    private String builderServiceKey;


    @Override
    public ResponseEntity<TokenResponseDto> buildToken(
            String tenant,
            Set<String> audience,
            IEnumToken.Types tokenType,
            TokenRequestDto tokenRequestDto) {
        if (!isTrustedBuilderCall()) {
            log.warn("Token build refused for tenant {}: missing or invalid builder service key", tenant);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        log.info("Call create Token By Tenant");
        try {
            return ResponseFactory.responseOk(tokenService.buildTokenAndSave(tenant, audience, tokenType, tokenRequestDto.getSubject(), tokenRequestDto.getClaims()));
        } catch (Throwable e) {
            log.error("<Error>: create Token By Tenant: {} ", e);
            return getBackExceptionResponse(e);
        }
    }

    @Override
    public ResponseEntity<Boolean> isTokenValid(
            Set<String> audience,
            IEnumToken.Types tokenType,
            String token,
            String subject) {
        log.info("Call is Token Valid");
        try {
            String tenant = requestContextService().getCurrentContext().getSenderTenant();
            return ResponseFactory.responseOk(tokenService.isTokenValid(tenant, audience, tokenType, token, subject));
        } catch (Throwable e) {
            log.error("<Error>: Invalid token: {} ", e);
            return getBackExceptionResponse(e);
        }
    }

    private boolean isTrustedBuilderCall() {
        if (builderServiceKey == null || builderServiceKey.isBlank()
                || !(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet)) {
            return false;
        }
        String presented = servlet.getRequest().getHeader(KmsBuilderKeyInterceptor.HEADER);
        return presented != null && MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8),
                builderServiceKey.getBytes(StandardCharsets.UTF_8));
    }
}

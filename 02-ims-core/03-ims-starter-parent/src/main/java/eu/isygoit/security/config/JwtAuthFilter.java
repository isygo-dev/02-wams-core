package eu.isygoit.security.config;

import eu.isygoit.jwt.IJwtService;
import eu.isygoit.jwt.filter.JwtKmsClientAuthFilter;
import eu.isygoit.service.RequestContextService;
import eu.isygoit.service.TokenServiceApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * The type Jwt auth filter.
 */
@Slf4j
@Component
public class JwtAuthFilter extends JwtKmsClientAuthFilter {

    public JwtAuthFilter(IJwtService jwtService, RequestContextService requestContextService, TokenServiceApi tokenService) {
        super(jwtService, requestContextService, tokenService);
    }

    /**
     * The account claims route is called by key-service during a login, without any user token. It is not open:
     * AccountClaimsController requires the service internal key.
     */
    @Override
    public java.util.List<String> skipUriPatterns() {
        return java.util.List.of(SecurityConfig.SERVICE_KEY_URI);
    }
}

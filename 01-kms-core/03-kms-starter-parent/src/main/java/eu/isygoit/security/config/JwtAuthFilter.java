package eu.isygoit.security.config;

import java.util.List;

import eu.isygoit.jwt.IJwtService;
import eu.isygoit.jwt.filter.JwtKmsAuthFilter;
import eu.isygoit.service.ITokenValidationService;
import eu.isygoit.service.RequestContextService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * The type Jwt auth filter.
 */
@Slf4j
@Component
public class JwtAuthFilter extends JwtKmsAuthFilter {

    public JwtAuthFilter(IJwtService jwtService, RequestContextService requestContextService, ITokenValidationService tokenService) {
        super(jwtService, requestContextService, tokenService);
    }

    /**
     * The token builder is called by services, possibly without a user token: it is protected by its own service key
     * (see TokenController).
     */
    @Override
    public List<String> skipUriPatterns() {
        return List.of("/**/private/token/builder");
    }
}

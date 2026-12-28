package eu.isygoit.config;

import eu.isygoit.jwt.JwtService;
import feign.Request;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.TimeUnit;

/**
 * Feign config of the calls to identity-service that must be made with the service identity, whatever the incoming
 * request carries (no token during a login). Used instead of {@link FeignConfig}, whose interceptor forwards the
 * caller credentials.
 */
public class ImsServiceAuthFeignConfig {

    @Value("${app.feign.api.internal-key:}")
    private String internalKey;

    @Bean
    public RequestInterceptor imsServiceAuthInterceptor() {
        return template -> template.header(JwtService.AUTHORIZATION, internalKey.trim());
    }

    /**
     * Short timeouts: the call is part of the login.
     */
    @Bean
    public Request.Options imsServiceAuthOptions() {
        return new Request.Options(2, TimeUnit.SECONDS, 5, TimeUnit.SECONDS, true);
    }
}

package eu.isygoit.config;

import feign.Request;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.TimeUnit;

/**
 * Feign config of the account claims call made to identity-service during a login (no token yet). Used instead of
 * {@link FeignConfig}, so that no caller credential is forwarded: the key of this API is added by
 * {@link eu.isygoit.jwt.interceptor.InternalApiKeyInterceptor}.
 */
public class ImsServiceAuthFeignConfig {

    /**
     * Short timeouts: the call is part of the login.
     */
    @Bean
    public Request.Options imsServiceAuthOptions() {
        return new Request.Options(2, TimeUnit.SECONDS, 5, TimeUnit.SECONDS, true);
    }
}

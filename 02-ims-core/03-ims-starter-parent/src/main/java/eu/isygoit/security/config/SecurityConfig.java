package eu.isygoit.security.config;

import eu.isygoit.config.AppProperties;
import eu.isygoit.helper.HmacHelper;
import eu.isygoit.jwt.filter.JwtKmsClientAuthFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The type Security config.
 */
@Slf4j
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Value used by the shared configuration when no dedicated internal HMAC key is configured.
     */
    private static final String DEFAULT_SHOULD_NOT_FILTER_KEY = "++SHOULD_NOT_FILTER$";

    /**
     * Same pattern as the one the JWT filter skips (see AbstractJwtAuthFilter).
     */
    /**
     * Any request path containing a "public" segment (former Ant pattern /public/*, not expressible as a PathPattern).
     */
    private static final String PUBLIC_SEGMENT = "public";

    /**
     * Route authenticated by the service internal key in its controller, not by a user token.
     */
    static final String SERVICE_KEY_URI = "/api/v1/private/account/claims";

    private static final String[] AUTH_URIS = {"/api/v1/auth/**"};

    private static final String[] API_DOCS_URIS = {
            "/v2/api-docs",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/swagger-resources",
            "/swagger-resources/**",
            "/configuration/ui",
            "/configuration/security",
            "/swagger-ui/**",
            "/webjars/**",
            "/swagger-ui.html"
    };
    /**
     * Minimum length expected for the JWT signing secret.
     */
    private static final int MIN_JWT_SECRET_LENGTH = 32;
    private final JwtKmsClientAuthFilter jwtAuthFilter;
    private final AppProperties appProperties;
    /**
     * Optional (not part of the constructor) so that the configuration can be built without a Spring context.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.core.env.Environment environment;

    private static boolean hasPublicSegment(jakarta.servlet.http.HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return false;
        }
        for (String segment : path.split("/")) {
            if (PUBLIC_SEGMENT.equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static RequestMatcher[] toMatchers(String[] patterns) {
        RequestMatcher[] matchers = new RequestMatcher[patterns.length];
        for (int i = 0; i < patterns.length; i++) {
            matchers[i] = PathPatternRequestMatcher.withDefaults().matcher(patterns[i]);
        }
        return matchers;
    }

    private static String[] concat(String[] first, String[] second) {
        String[] result = new String[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    private static String[] split(String value) {
        if (!StringUtils.hasText(value)) {
            return new String[0];
        }
        return StringUtils.tokenizeToStringArray(value, ",");
    }

    /**
     * Security filter chain security filter chain.
     *
     * @param http the http
     * @return the security filter chain
     * @throws Exception the exception
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        warnOnWeakSettings();

        // CORS is handled before authentication (preflight requests carry no credentials)
        http.cors(Customizer.withDefaults());
        http.csrf(csrf -> csrf.disable());

        if (appProperties.isSecurityStrictPerimeter()) {
            // Strict perimeter: only public routes, auth routes, (optionally) API docs and internally signed calls
            // (same criteria as the JWT filter's own skip rules) are open; everything else needs authentication.
            RequestMatcher publicMatcher = SecurityConfig::hasPublicSegment;
            RequestMatcher internalSignedMatcher = this::hasValidInternalSignature;
            String[] defaultOpenUris = appProperties.isSecurityExposeApiDocs()
                    ? concat(AUTH_URIS, API_DOCS_URIS) : AUTH_URIS;
            // Extra public routes of this service (probes...), app.security.public-paths
            final String[] openUris = concat(defaultOpenUris, split(appProperties.getSecurityPublicPaths()));
            http.authorizeHttpRequests(auth -> auth
                    .requestMatchers(publicMatcher).permitAll()
                    .requestMatchers(toMatchers(openUris)).permitAll()
                    .requestMatchers(internalSignedMatcher).permitAll()
                    .requestMatchers(toMatchers(new String[]{SERVICE_KEY_URI})).permitAll()
                    .anyRequest().authenticated());
        } else {
            // Legacy behavior (default): kept unchanged until app.security.strict-perimeter is enabled.
            http.authorizeHttpRequests(auth -> auth
                    .requestMatchers(AUTH_URIS).permitAll()
                    .requestMatchers(API_DOCS_URIS).permitAll()
                    .requestMatchers("**").permitAll()
                    .anyRequest().authenticated());
        }

        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Configure web mvc configurer.
     *
     * @return the web mvc configurer
     */
    @Bean
    public WebMvcConfigurer configure() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry reg) {
                reg.addMapping("/**")
                        .allowedOrigins(split(appProperties.getCorsAllowedOrigins()))
                        .allowedMethods(split(appProperties.getCorsAllowedMethods()))
                        .allowedHeaders(split(appProperties.getCorsAllowedHeaders()))
                ;
            }
        };
    }

    private boolean hasValidInternalSignature(jakarta.servlet.http.HttpServletRequest request) {
        String signature = request.getHeader("X-Auth-Signature");
        String message = request.getHeader("X-Auth-Message");
        return StringUtils.hasText(signature) && StringUtils.hasText(message)
                && HmacHelper.validateHmac(message, signature, appProperties.getShouldNotFilterKey());
    }

    /**
     * Fails the startup (when app.security.fail-fast=true) if a security-critical secret is missing or weak.
     * Only the names of the offending settings are reported, never their values.
     */
    private void failFastOnWeakSecrets() {
        if (!appProperties.isSecurityFailFast()) {
            return;
        }
        java.util.List<String> problems = new java.util.ArrayList<>();
        String hmacKey = appProperties.getShouldNotFilterKey();
        if (!StringUtils.hasText(hmacKey) || DEFAULT_SHOULD_NOT_FILTER_KEY.equals(hmacKey)) {
            problems.add("app.feign.shouldNotFilterKey is missing or has its well-known default value");
        }
        String jwtSecret = environment == null ? null : environment.getProperty("app.jwt.secretKey");
        if (!StringUtils.hasText(jwtSecret) || jwtSecret.length() < MIN_JWT_SECRET_LENGTH) {
            problems.add("app.jwt.secretKey is missing or shorter than " + MIN_JWT_SECRET_LENGTH + " characters");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to start with weak security settings: " + String.join("; ", problems));
        }
    }

    private void warnOnWeakSettings() {
        failFastOnWeakSecrets();
        if (!appProperties.isSecurityStrictPerimeter()) {
            log.warn("Security: strict perimeter is disabled (app.security.strict-perimeter=false); "
                    + "authentication relies on the JWT filter only");
        }
        if ("*".equals(appProperties.getCorsAllowedOrigins())) {
            log.warn("Security: CORS allows every origin (app.cors.allowed-origins=*); restrict it in production");
        }
        if (DEFAULT_SHOULD_NOT_FILTER_KEY.equals(appProperties.getShouldNotFilterKey())) {
            log.warn("Security: the internal HMAC key (app.feign.shouldNotFilterKey) is the well-known default value; "
                    + "anyone able to forge X-Auth-Signature headers can bypass JWT authentication. Configure a secret value");
        }
    }
}

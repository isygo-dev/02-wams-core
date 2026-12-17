package eu.isygoit.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import eu.isygoit.service.RequestContextService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Per-tenant request rate limit (US-KMS-050): fixed one-second window per tenant, with a separate budget for the
 * cryptographic operations. Exceeding it answers HTTP 429 with Retry-After. Disabled by default (0); the counters are
 * local to the node (the effective cluster limit is the limit times the number of nodes).
 */
@Slf4j
@Component
public class TenantRateLimitInterceptor implements HandlerInterceptor {

    private static final Pattern CRYPTO_PATH = Pattern.compile("(?i).*/(encrypt|decrypt|re-?encrypt|sign|verify|generate[a-z-]*|mac|random)(/.*)?$");

    @Value("${app.kms.quota.requests-per-second:0}")
    private int requestsPerSecond = 0;

    @Value("${app.kms.quota.crypto-requests-per-second:0}")
    private int cryptoRequestsPerSecond = 0;

    @Autowired(required = false)
    private RequestContextService requestContextService;

    @Autowired(required = false)
    private eu.isygoit.service.impl.TenantQuotaService tenantQuotaService;

    private final Cache<String, AtomicInteger> windows = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(1))
            .maximumSize(50_000)
            .build();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (requestContextService == null) {
            return true;
        }
        String tenant;
        try {
            tenant = requestContextService.getCurrentContext().getSenderTenant();
        } catch (Exception e) {
            return true;
        }
        if (tenant == null) {
            return true;
        }
        int all = tenantQuotaService != null ? tenantQuotaService.limit(tenant, "requests-per-second", requestsPerSecond) : requestsPerSecond;
        int cryptoLimit = tenantQuotaService != null
                ? tenantQuotaService.limit(tenant, "crypto-requests-per-second", cryptoRequestsPerSecond) : cryptoRequestsPerSecond;
        if (all <= 0 && cryptoLimit <= 0) {
            return true;
        }
        boolean crypto = CRYPTO_PATH.matcher(request.getRequestURI()).matches();
        if (all > 0 && count(tenant + "|all") > all) {
            return reject(response, tenant);
        }
        if (crypto && cryptoLimit > 0 && count(tenant + "|crypto") > cryptoLimit) {
            return reject(response, tenant);
        }
        return true;
    }

    private int count(String key) {
        return windows.get(key, k -> new AtomicInteger()).incrementAndGet();
    }

    private boolean reject(HttpServletResponse response, String tenant) {
        log.warn("Rate limit exceeded for tenant {}", tenant);
        response.setStatus(429);
        response.setHeader("Retry-After", "1");
        response.setContentType("application/json");
        try {
            response.getWriter().write("{\"code\":\"Throttling\",\"message\":\"Request rate exceeded\",\"requestId\":\""
                    + String.valueOf(org.slf4j.MDC.get("requestId")) + "\"}");
        } catch (java.io.IOException ignored) {
            // the status and the Retry-After header are enough
        }
        return false;
    }
}

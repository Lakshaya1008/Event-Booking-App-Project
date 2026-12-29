package com.event.tickets.config;

import com.event.tickets.exceptions.ErrorCode;
import com.event.tickets.util.ErrorWriter;
import io.github.bucket4j.ConsumptionProbe;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UrlPathHelper;

/**
 * Runs after Spring Security (so the caller is known) and before UserAccessFilter, so a limited
 * request costs no user query and no Keycloak call.
 */
@Component
@Order(0)
@RequiredArgsConstructor
@Slf4j
public class RateLimitingFilter implements Filter {

    /** Upper bound per cache, so a flood of distinct clients cannot grow memory without limit. */
    static final long MAX_TRACKED_CLIENTS = 100_000;

    private static final Pattern SALES_EXPORT = Pattern.compile("/api/v1/events/[^/]+/sales-report\\.xlsx");

    private final SharedRateLimits sharedLimits;

    private final Cache<String, Bucket> ipBuckets = Caffeine.newBuilder()
            .expireAfterAccess(1, TimeUnit.HOURS)
            .maximumSize(MAX_TRACKED_CLIENTS)
            .build();

    private final Cache<String, Bucket> authBuckets = Caffeine.newBuilder()
            .expireAfterAccess(1, TimeUnit.HOURS)
            .maximumSize(MAX_TRACKED_CLIENTS)
            .build();

    private final Cache<String, Bucket> userBuckets = Caffeine.newBuilder()
            .expireAfterAccess(1, TimeUnit.HOURS)
            .maximumSize(MAX_TRACKED_CLIENTS)
            .build();

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest  httpRequest  = (HttpServletRequest)  request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String clientIp = getClientIP(httpRequest);
        String path     = httpRequest.getRequestURI();

        Bucket bucket;

        if (isAuthEndpoint(path)) {
            bucket = authBuckets.get(clientIp, k -> createAuthBucket());
        } else {
            String userId = extractUserIdFromSecurityContext();
            if (userId != null) {
                bucket = userBuckets.get(userId, k -> createAuthenticatedUserBucket());
            } else {
                bucket = ipBuckets.get(clientIp, k -> createPublicBucket());
            }
        }

        ConsumptionProbe attempt = bucket.tryConsumeAndReturnRemaining(1);
        long waitSeconds = attempt.isConsumed()
                ? sharedLimitWait(httpRequest, clientIp)
                : TimeUnit.NANOSECONDS.toSeconds(attempt.getNanosToWaitForRefill()) + 1;
        if (waitSeconds == 0) {
            chain.doFilter(request, response);
        } else {
            log.warn("Rate limit exceeded: path={}, ip={}", path, clientIp);
            ErrorWriter.writeRateLimited(httpResponse, waitSeconds);
        }
    }

    /** The stricter limits for signed-in actions (design Part 14 section 3). 0 means allowed. */
    private long sharedLimitWait(HttpServletRequest request, String clientIp) {
        String userId = extractUserIdFromSecurityContext();
        if (userId == null) {
            return 0; // Spring Security refuses these calls to anonymous callers
        }
        // the decoded path, as the controllers see it: an encoded letter must not slip past
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        String method = request.getMethod();
        boolean read = "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);

        long wait = 0;
        if (!read && isAdmin()) {
            wait = sharedLimits.tryConsume("admin:" + userId, 60, Duration.ofMinutes(1));
        }
        if (wait != 0) {
            return wait;
        }
        if ("POST".equals(method) && "/api/v1/invites/redeem".equals(path)) {
            wait = sharedLimits.tryConsume("invite-redeem:user:" + userId, 10, Duration.ofHours(1));
            return wait != 0 ? wait
                    : sharedLimits.tryConsume("invite-redeem:ip:" + clientIp, 10, Duration.ofHours(1));
        }
        if ("POST".equals(method) && "/api/v1/invites".equals(path)) {
            return sharedLimits.tryConsume("invite-create:" + userId, 50, Duration.ofDays(1));
        }
        if ("POST".equals(method) && "/api/v1/ticket-validations".equals(path)) {
            // shortcut: per staff user, key on the device once scans send a device id
            return sharedLimits.tryConsume("scan:" + userId, 120, Duration.ofMinutes(1));
        }
        if (read && SALES_EXPORT.matcher(path).matches()) {
            return sharedLimits.tryConsume("export:" + userId, 5, Duration.ofHours(1));
        }
        return 0;
    }

    private boolean isAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    /** 10 req/min for auth endpoints */
    private Bucket createAuthBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.classic(10, Refill.intervally(10, Duration.ofMinutes(1))))
                .build();
    }

    /** 300 req/min per authenticated user */
    private Bucket createAuthenticatedUserBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.classic(300, Refill.intervally(300, Duration.ofMinutes(1))))
                .build();
    }

    /** 60 req/min per IP for public endpoints */
    private Bucket createPublicBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.classic(60, Refill.intervally(60, Duration.ofMinutes(1))))
                .build();
    }

    private boolean isAuthEndpoint(String path) {
        return path.contains("/auth/login")
                || path.contains("/auth/register")
                || path.contains("/auth/refresh")
                || path.contains("/auth/logout")
                || path.contains("/token");
    }

    private String extractUserIdFromSecurityContext() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            return jwt.getSubject();
        }
        return null;
    }

    /**
     * The address of the client as the servlet container sees it. X-Forwarded-For is NOT read
     * here: any caller can send that header and would get a fresh bucket per request. Behind a
     * proxy that you list in server.tomcat.remoteip.internal-proxies, server.forward-headers-strategy=native
     * makes the container resolve the real client address into getRemoteAddr() (see application.properties).
     */
    private String getClientIP(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}

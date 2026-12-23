package com.event.tickets.filters;

import com.event.tickets.exceptions.ErrorCode;
import com.event.tickets.util.ErrorWriter;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.KeycloakAdminService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * One check per authenticated request that the caller is a real, usable user of this app.
 *
 * Replaces UserProvisioningFilter and ApprovalGateFilter, which each loaded the user from the
 * database and each asked Keycloak whether the user exists: two queries and two Keycloak calls per
 * request. This filter does one of each, then applies the approval gate.
 *
 * For a request with a JWT:
 *   - subject missing or not a UUID          → 401
 *   - no user row in the database            → 401 (users are never auto-created here)
 *   - user row with no approval status       → 500 (corrupt state)
 *   - Keycloak unreachable                   → 503 (an outage is not a missing account)
 *   - user deleted in Keycloak               → 401
 *   - PENDING or REJECTED, on a gated path   → 403
 * Requests without a JWT pass through; Spring Security decides whether they are allowed.
 *
 * The approval gate does not apply to {@link #UNGATED_PATHS}: registration, invite redemption
 * (how a pending user gets a role), public event browsing, health and API docs. The user still
 * has to exist on those paths, as before.
 */
@Component
@Order(1)
@Slf4j
public class UserAccessFilter extends OncePerRequestFilter {

    static final List<String> UNGATED_PATHS = List.of(
            "/api/v1/auth",
            "/api/v1/published-events",
            "/api/v1/invites/redeem",
            "/actuator",
            "/swagger-ui",
            "/v3/api-docs");

    private final UserRepository userRepository;
    private final ObjectProvider<KeycloakAdminService> keycloakAdminService;

    public UserAccessFilter(UserRepository userRepository,
                            ObjectProvider<KeycloakAdminService> keycloakAdminService) {
        this.userRepository = userRepository;
        this.keycloakAdminService = keycloakAdminService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            filterChain.doFilter(request, response);
            return;
        }

        String subject = jwt.getSubject();
        if (subject == null) {
            ErrorWriter.write(response, ErrorCode.UNAUTHENTICATED);
            return;
        }
        UUID userId;
        try {
            userId = UUID.fromString(subject);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid JWT subject format: sub={}", subject);
            ErrorWriter.write(response, ErrorCode.UNAUTHENTICATED);
            return;
        }

        User user = userRepository.findById(userId).orElse(null);
        if (user == null && isClaimAccount(request)) {
            // the one call an unprovisioned account may make: it creates the missing record
            filterChain.doFilter(request, response);
            return;
        }
        if (user == null) {
            log.warn("User not found in database: userId={}", userId);
            ErrorWriter.write(response, ErrorCode.ACCOUNT_NOT_SET_UP);
            return;
        }

        ApprovalStatus status = user.getApprovalStatus();
        if (status == null) {
            log.error("Invalid user state: null approval status for userId={}", userId);
            ErrorWriter.write(response, ErrorCode.INTERNAL_ERROR);
            return;
        }

        KeycloakAdminService keycloak = keycloakAdminService.getIfAvailable();
        if (keycloak != null) {
            boolean exists;
            try {
                exists = keycloak.userExists(userId);
            } catch (Exception e) {
                log.error("Failed to verify user in identity provider: userId={}", userId, e);
                ErrorWriter.write(response, ErrorCode.SERVICE_UNAVAILABLE);
                return;
            }
            if (!exists) {
                ErrorWriter.write(response, ErrorCode.UNAUTHENTICATED);
                return;
            }
        }

        if (isGated(request) && (status == ApprovalStatus.PENDING || status == ApprovalStatus.REJECTED)) {
            log.warn("APPROVAL GATE BLOCK: {} - userId={}, path={}", status, userId, request.getRequestURI());
            ErrorWriter.write(response, status == ApprovalStatus.PENDING ? ErrorCode.ROLE_PENDING : ErrorCode.NOT_ALLOWED);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /** The request path without the servlet context path. */
    private static String pathWithoutContext(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return path;
    }

    static boolean isClaimAccount(HttpServletRequest request) {
        return "POST".equals(request.getMethod())
                && "/api/v1/auth/claim-account".equals(pathWithoutContext(request));
    }

    static boolean isGated(HttpServletRequest request) {
        final String p = pathWithoutContext(request);
        // match whole path segments: "/api/v1/auth" must not also match "/api/v1/authors"
        // ('.' still allowed so "/swagger-ui.html" and "/v3/api-docs.yaml" stay ungated)
        return UNGATED_PATHS.stream().noneMatch(u -> p.startsWith(u)
                && (p.length() == u.length() || "/.".indexOf(p.charAt(u.length())) >= 0));
    }
}

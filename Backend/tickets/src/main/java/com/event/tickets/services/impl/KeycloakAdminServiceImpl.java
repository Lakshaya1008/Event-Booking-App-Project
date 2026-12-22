package com.event.tickets.services.impl;

import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.KeycloakOperationException;
import com.event.tickets.exceptions.KeycloakUserCreationException;
import com.event.tickets.exceptions.KeycloakUserDeletionException;
import com.event.tickets.exceptions.KeycloakUserUpdateException;
import com.event.tickets.exceptions.UserNotFoundException;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.KeycloakAdminService;
import com.event.tickets.services.SystemUserProvider;
import io.github.resilience4j.retry.annotation.Retry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import jakarta.ws.rs.NotFoundException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import com.event.tickets.util.RequestCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RoleResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.representations.idm.RoleRepresentation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import static com.event.tickets.util.RequestUtil.extractClientIp;
import static com.event.tickets.util.RequestUtil.extractUserAgent;
import static com.event.tickets.util.RequestUtil.getCurrentRequest;

/**
 * Keycloak Admin Service Implementation
 *
 * Backend integration with Keycloak Admin API for role management.
 * This service is the SOLE authority for invoking Keycloak Admin operations.
 *
 * Security Model:
 * - Backend authenticates with Keycloak using admin credentials
 * - No frontend access to Keycloak Admin API
 * - All operations require ADMIN role (enforced at controller level)
 * - Roles managed exclusively by Keycloak (no DB persistence)
 *
 * Error Handling:
 * - Wraps Keycloak API exceptions in application-specific exceptions
 * - Provides detailed error messages for troubleshooting
 * - Logs all administrative operations
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KeycloakAdminServiceImpl implements KeycloakAdminService {

    private final Keycloak keycloakAdminClient;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final ObjectProvider<SystemUserProvider> systemUserProviderProvider;

    @Value("${keycloak.admin.target-realm}")
    private String realm;

    @Override
    @Transactional
    @Retry(name = "keycloak")
    public void assignRoleToUser(UUID userId, String roleName) {
        log.info("Assigning role '{}' to user '{}'", roleName, userId);

        if (!isValidRole(roleName)) {
            throw new KeycloakOperationException(
                    String.format("Invalid role name: %s. Valid roles are: ADMIN, ORGANIZER, ATTENDEE, STAFF", roleName));
        }

        try {

            // Note: DB existence check removed to allow role assignment during registration
            // before DB user is persisted. Keycloak API will fail if user does not exist in Keycloak.

            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            // Get role representation
            RoleResource roleResource = realmResource.roles().get(roleName);
            RoleRepresentation role = roleResource.toRepresentation();

            // Assign role to user
            userResource.roles().realmLevel().add(Collections.singletonList(role));
            RequestCache.evict(rolesKey(userId));

            log.info("Successfully assigned role '{}' to user '{}'", roleName, userId);

            // Audit log - get current user (ADMIN who performed action)
            User actor = getCurrentUser();
            if (actor == null) {
                actor = systemUserProviderProvider.getObject().getSystemUser();
            }
            HttpServletRequest request = getCurrentRequest();
            String ipAddress = extractClientIp(request);

            // For audit, try to find target user in DB; may be null during registration
            User targetUser = userRepository.findById(userId).orElse(null);

            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.ROLE_ASSIGNED)
                    .actor(actor)
                    .targetUser(targetUser)
                    .resourceType("Role")
                    .details(String.format("Assigned role: %s", roleName))
                    .ipAddress(ipAddress)
                    .userAgent(extractUserAgent(request))
                    .build();

            auditLogService.saveAuditLog(auditLog);

        } catch (NotFoundException e) {
            log.error("Keycloak resource not found: userId={}, roleName={}", userId, roleName, e);
            throw new KeycloakOperationException(
                    String.format("User or role not found in Keycloak: user=%s, role=%s", userId, roleName),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to assign role '{}' to user '{}'", roleName, userId, e);
            throw new KeycloakOperationException(
                    String.format("Failed to assign role '%s' to user '%s': %s", roleName, userId, e.getMessage()),
                    e
            );
        }
    }

    @Override
    @Transactional
    public void revokeRoleFromUser(UUID userId, String roleName) {
        log.info("Revoking role '{}' from user '{}'", roleName, userId);

        try {
            // Verify user exists in our database
            if (!userRepository.existsById(userId)) {
                throw new UserNotFoundException(
                        String.format("User with ID '%s' not found", userId)
                );
            }

            User targetUser = userRepository.findById(userId)
                    .orElseThrow(() -> new UserNotFoundException("User not found"));

            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            // Get role representation
            RoleResource roleResource = realmResource.roles().get(roleName);
            RoleRepresentation role = roleResource.toRepresentation();

            userResource.roles().realmLevel().remove(Collections.singletonList(role));
            RequestCache.evict(rolesKey(userId));

            log.info("Successfully revoked role '{}' from user '{}'", roleName, userId);

            // Audit log
            User actor = getCurrentUser();
            if (actor == null) {
                actor = systemUserProviderProvider.getObject().getSystemUser();
            }
            HttpServletRequest request = getCurrentRequest();
            String ipAddress = extractClientIp(request);

            AuditLog auditLog = AuditLog.builder()
                    .action(AuditAction.ROLE_REVOKED)
                    .actor(actor)
                    .targetUser(targetUser)
                    .resourceType("Role")
                    .details(String.format("Revoked role: %s", roleName))
                    .ipAddress(ipAddress)
                    .userAgent(extractUserAgent(request))
                    .build();

            auditLogService.saveAuditLog(auditLog);

        } catch (NotFoundException e) {
            log.error("Keycloak resource not found: userId={}, roleName={}", userId, roleName, e);
            throw new KeycloakOperationException(
                    String.format("User or role not found in Keycloak: user=%s, role=%s", userId, roleName),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to revoke role '{}' from user '{}'", roleName, userId, e);
            throw new KeycloakOperationException(
                    String.format("Failed to revoke role '%s' from user '%s': %s", roleName, userId, e.getMessage()),
                    e
            );
        }
    }

    /**
     * Roles are cached for the rest of the current HTTP request (see {@link RequestCache}), so the
     * filter, authorization checks and services share one Keycloak call. Assigning or revoking a
     * role clears the entry.
     */
    @Override
    public List<String> getUserRoles(UUID userId) {
        List<String> roles = RequestCache.get(rolesKey(userId), () -> List.copyOf(fetchUserRoles(userId)));
        return new java.util.ArrayList<>(roles);
    }

    private static String rolesKey(UUID userId) {
        return "keycloak-roles:" + userId;
    }

    private List<String> fetchUserRoles(UUID userId) {
        log.debug("Fetching roles for user '{}'", userId);

        try {
            // Verify user exists in our database
            if (!userRepository.existsById(userId)) {
                throw new UserNotFoundException(
                        String.format("User with ID '%s' not found", userId)
                );
            }

            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            // Get realm-level roles assigned to user
            List<RoleRepresentation> roles = userResource.roles().realmLevel().listEffective();

            List<String> roleNames = roles.stream()
                    .map(RoleRepresentation::getName)
                    .filter(this::isApplicationRole) // Filter out Keycloak default roles
                    .collect(Collectors.toList());

            log.debug("User '{}' has roles: {}", userId, roleNames);
            return roleNames;

        } catch (NotFoundException e) {
            log.error("User not found in Keycloak: userId={}", userId, e);
            throw new KeycloakOperationException(
                    String.format("User not found in Keycloak: %s", userId),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to fetch roles for user '{}'", userId, e);
            throw new KeycloakOperationException(
                    String.format("Failed to fetch roles for user '%s': %s", userId, e.getMessage()),
                    e
            );
        }
    }

    @Override
    public List<String> getAvailableRoles() {
        log.debug("Fetching available roles");

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);

            List<RoleRepresentation> roles = realmResource.roles().list();

            List<String> roleNames = roles.stream()
                    .map(RoleRepresentation::getName)
                    .filter(this::isApplicationRole) // Filter out Keycloak default roles
                    .collect(Collectors.toList());

            log.debug("Available roles: {}", roleNames);
            return roleNames;

        } catch (Exception e) {
            log.error("Failed to fetch available roles", e);
            throw new KeycloakOperationException(
                    String.format("Failed to fetch available roles: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public boolean userHasRole(UUID userId, String roleName) {
        try {
            List<String> userRoles = getUserRoles(userId);
            return userRoles.contains(roleName);
        } catch (Exception e) {
            log.warn("Failed to check if user '{}' has role '{}'", userId, roleName, e);
            return false;
        }
    }

    public boolean isUserEnabled(UUID userId) {
        try {
            org.keycloak.representations.idm.UserRepresentation user = keycloakAdminClient
                    .realm(realm)
                    .users()
                    .get(userId.toString())
                    .toRepresentation();
            return user.isEnabled();
        } catch (Exception e) {
            throw new KeycloakOperationException(
                    String.format("Failed to verify enabled state for user '%s': %s", userId, e.getMessage()),
                    e
            );
        }
    }

    /**
     * Splits a display name at its last space: "Mary Ann Smith" gives "Mary Ann" and "Smith". A
     * single word is used for both parts, because Keycloak needs a non-empty last name.
     */
    private static String[] splitName(String name) {
        String trimmed = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (trimmed.isEmpty()) {
            return new String[] {"User", "User"};
        }
        int space = trimmed.lastIndexOf(' ');
        return space < 0
                ? new String[] {trimmed, trimmed}
                : new String[] {trimmed.substring(0, space), trimmed.substring(space + 1)};
    }

    @Override
    public UUID createUser(String email, String password, String name) {
        log.info("Creating new user in Keycloak: email={}, name={}", email, name);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);

            // Create credential representation
            org.keycloak.representations.idm.CredentialRepresentation credential =
                    new org.keycloak.representations.idm.CredentialRepresentation();
            credential.setType(org.keycloak.representations.idm.CredentialRepresentation.PASSWORD);
            credential.setValue(password);
            credential.setTemporary(false);

            // Create user representation
            org.keycloak.representations.idm.UserRepresentation userRep =
                    new org.keycloak.representations.idm.UserRepresentation();
            // Normalize to lowercase: Keycloak usernames are case-sensitive at creation but
            // may resolve differently at login time. Always store lowercase to guarantee
            // that login("user@gmail.com") matches the stored username "user@gmail.com".
            String normalizedEmail = email.trim().toLowerCase();
            userRep.setUsername(normalizedEmail);
            userRep.setEmail(normalizedEmail);
            // Keycloak 26 refuses a password login ("Account is not fully set up") unless both first and
            // last name are present, so the single name we hold is split into the two.
            String[] names = splitName(name);
            userRep.setFirstName(names[0]);
            userRep.setLastName(names[1]);
            userRep.setEnabled(false); // Disable until admin approval
            userRep.setEmailVerified(false); // Can be set to true if email verification not required
            userRep.setRequiredActions(java.util.Collections.emptyList()); // Prevent Keycloak from setting default required actions
            userRep.setCredentials(java.util.List.of(credential)); // Set credentials at creation time

            // Create user in Keycloak
            jakarta.ws.rs.core.Response response = realmResource.users().create(userRep);

            if (response.getStatus() != 201) {
                String errorMsg = String.format(
                        "Failed to create user in Keycloak. Status: %d, Reason: %s",
                        response.getStatus(),
                        response.getStatusInfo().getReasonPhrase()
                );
                log.error(errorMsg);
                throw new com.event.tickets.exceptions.KeycloakUserCreationException(errorMsg);
            }

            // Extract user ID from Location header
            String locationHeader = response.getHeaderString("Location");
            if (locationHeader == null) {
                throw new com.event.tickets.exceptions.KeycloakUserCreationException(
                        "Failed to extract user ID from Keycloak response"
                );
            }

            String userId = locationHeader.substring(locationHeader.lastIndexOf('/') + 1);
            UUID keycloakUserId = UUID.fromString(userId);

            // --- FIX: Explicitly set password after user creation ---
            UserResource userResource = realmResource.users().get(userId);
            org.keycloak.representations.idm.CredentialRepresentation cred =
                    new org.keycloak.representations.idm.CredentialRepresentation();
            cred.setType(org.keycloak.representations.idm.CredentialRepresentation.PASSWORD);
            cred.setValue(password);
            cred.setTemporary(false);
            userResource.resetPassword(cred);
            // --- END FIX ---

            log.info("Successfully created user in Keycloak: userId={}, email={}", keycloakUserId, email);
            return keycloakUserId;

        } catch (Exception e) {
            log.error("Failed to create user in Keycloak: email={}", email, e);
            throw new com.event.tickets.exceptions.KeycloakUserCreationException(
                    String.format("Failed to create user in Keycloak: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public void deleteUser(UUID userId) {
        log.info("Deleting user from Keycloak: userId={}", userId);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());
            userResource.remove();
            RequestCache.evict(rolesKey(userId));

            log.info("Successfully deleted user from Keycloak: userId={}", userId);

        } catch (NotFoundException e) {
            log.warn("User not found in Keycloak during deletion: userId={}", userId);
            // Don't throw exception if user doesn't exist (already deleted or never existed)
        } catch (Exception e) {
            log.error("Failed to delete user from Keycloak: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserDeletionException(
                    String.format("Failed to delete user from Keycloak: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public boolean userExists(UUID userId) {
        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());
            userResource.toRepresentation(); // Will throw NotFoundException if user doesn't exist
            return true;
        } catch (NotFoundException e) {
            return false;
        } catch (Exception e) {
            // An outage is not the same as "user missing": callers must not treat it as 401.
            log.error("Error checking if user exists: userId={}", userId, e);
            throw new KeycloakOperationException("Identity provider unavailable", e);
        }
    }

    @Override
    public void setUserEnabled(UUID userId, boolean enabled) {
        log.info("Setting user enabled status in Keycloak: userId={}, enabled={}", userId, enabled);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            org.keycloak.representations.idm.UserRepresentation userRep = userResource.toRepresentation();
            userRep.setEnabled(enabled);
            userResource.update(userRep);

            log.info("Successfully updated user enabled status: userId={}, enabled={}", userId, enabled);

        } catch (NotFoundException e) {
            log.error("User not found in Keycloak: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("User not found in Keycloak: %s", userId),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to update user enabled status: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("Failed to update user enabled status: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public void setEmailVerified(UUID userId, boolean verified) {
        log.info("Setting email verified status in Keycloak: userId={}, verified={}", userId, verified);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            org.keycloak.representations.idm.UserRepresentation userRep = userResource.toRepresentation();
            userRep.setEmailVerified(verified);
            userResource.update(userRep);

            log.info("Successfully updated email verified status: userId={}, verified={}", userId, verified);

        } catch (NotFoundException e) {
            log.error("User not found in Keycloak: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("User not found in Keycloak: %s", userId),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to update email verified status: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("Failed to update email verified status: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public void clearRequiredActions(UUID userId) {
        log.info("Clearing required actions in Keycloak: userId={}", userId);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            org.keycloak.representations.idm.UserRepresentation userRep = userResource.toRepresentation();
            userRep.setRequiredActions(java.util.Collections.emptyList());
            userResource.update(userRep);

            log.info("Successfully cleared required actions: userId={}", userId);

        } catch (NotFoundException e) {
            log.error("User not found in Keycloak: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("User not found in Keycloak: %s", userId),
                    e
            );
        } catch (Exception e) {
            log.error("Failed to clear required actions: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("Failed to clear required actions: %s", e.getMessage()),
                    e
            );
        }
    }

    @Override
    public boolean userExistsByEmail(String email) {
        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            List<org.keycloak.representations.idm.UserRepresentation> users = realmResource.users()
                    .searchByEmail(email, true);
            return !users.isEmpty();
        } catch (Exception e) {
            log.error("Error checking if user exists by email: {}", email, e);
            return false;
        }
    }

    @Override
    public UUID getUserIdByEmail(String email) {
        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            List<org.keycloak.representations.idm.UserRepresentation> users = realmResource.users()
                    .searchByEmail(email, true);
            if (!users.isEmpty()) {
                String userId = users.get(0).getId();
                return UUID.fromString(userId);
            }
            return null;
        } catch (Exception e) {
            log.error("Error getting user ID by email: {}", email, e);
            return null;
        }
    }

    @Override
    public void activateUser(UUID userId) {
        log.info("Activating user in Keycloak (single atomic update): userId={}", userId);

        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            UserResource userResource = realmResource.users().get(userId.toString());

            // Single GET
            org.keycloak.representations.idm.UserRepresentation userRep = userResource.toRepresentation();

            // Set all three fields before the PUT
            userRep.setEnabled(true);
            userRep.setEmailVerified(true);
            userRep.setRequiredActions(java.util.Collections.emptyList());

            // Single PUT — atomic, no race condition
            userResource.update(userRep);

            log.info("Successfully activated user (enabled=true, emailVerified=true, requiredActions=[]): userId={}", userId);

        } catch (NotFoundException e) {
            log.error("User not found in Keycloak during activation: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("User not found in Keycloak: %s", userId), e
            );
        } catch (Exception e) {
            log.error("Failed to activate user in Keycloak: userId={}", userId, e);
            throw new com.event.tickets.exceptions.KeycloakUserUpdateException(
                    String.format("Failed to activate user in Keycloak: %s", e.getMessage()), e
            );
        }
    }

    /**
     * Filters out Keycloak default/system roles.
     * Only returns application-specific roles.
     *
     * @param roleName The role name to check
     * @return true if it's an application role
     */
    private boolean isApplicationRole(String roleName) {
        // Filter out Keycloak default roles
        return !roleName.startsWith("default-roles-") &&
                !roleName.equals("offline_access") &&
                !roleName.equals("uma_authorization") &&
                !roleName.startsWith("realm-");
    }

    /**
     * Gets current authenticated user from security context.
     * Extracts user ID from JWT subject claim.
     */
    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt) {
            Jwt jwt = (Jwt) authentication.getPrincipal();
            String userId = jwt.getSubject();
            if (userId != null) {
                try {
                    return userRepository.findById(UUID.fromString(userId)).orElse(null);
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid user ID format in JWT: {}", userId);
                    return null;
                }
            }
        }
        log.warn("Could not extract user from security context");
        return null;
    }

    @Override
    public int getUserCount() {
        try {
            RealmResource realmResource = keycloakAdminClient.realm(realm);
            // Get count of users in realm; this is a lightweight API call
            int count = (int) realmResource.users().count();
            log.debug("FIX #29: Keycloak user count = {}", count);
            return count;
        } catch (Exception e) {
            log.error("FIX #29: Failed to get user count from Keycloak: {}", e.getMessage());
            throw e;  // Let health indicator catch this
        }
    }

    private boolean isValidRole(String roleName) {
        if (roleName == null) {
            return false;
        }
        return roleName.equals("ADMIN") ||
                roleName.equals("ORGANIZER") ||
                roleName.equals("ATTENDEE") ||
                roleName.equals("STAFF");
    }
}
package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.impl.KeycloakAdminServiceImpl;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RoleMappingResource;
import org.keycloak.admin.client.resource.RoleResource;
import org.keycloak.admin.client.resource.RoleScopeResource;
import org.keycloak.admin.client.resource.RolesResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.idm.RoleRepresentation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Roles are fetched from Keycloak at most once per HTTP request, and a role change in the same
 * request is seen right away.
 */
@DisplayName("KeycloakAdminServiceImpl: roles cached per request")
class KeycloakAdminServiceImplRoleCacheTest {

    private RoleScopeResource realmLevel;
    private KeycloakAdminServiceImpl service;
    private final UUID userId = UUID.randomUUID();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        Keycloak keycloak = mock(Keycloak.class);
        RealmResource realm = mock(RealmResource.class);
        UsersResource users = mock(UsersResource.class);
        UserResource user = mock(UserResource.class);
        RoleMappingResource mappings = mock(RoleMappingResource.class);
        realmLevel = mock(RoleScopeResource.class);
        RolesResource roles = mock(RolesResource.class);
        RoleResource staffRole = mock(RoleResource.class);
        when(keycloak.realm("r")).thenReturn(realm);
        when(realm.users()).thenReturn(users);
        when(users.get(userId.toString())).thenReturn(user);
        when(user.roles()).thenReturn(mappings);
        when(mappings.realmLevel()).thenReturn(realmLevel);
        when(realm.roles()).thenReturn(roles);
        when(roles.get("STAFF")).thenReturn(staffRole);
        when(staffRole.toRepresentation()).thenReturn(role("STAFF"));
        when(realmLevel.listEffective())
                .thenReturn(List.of(role("ATTENDEE")))
                .thenReturn(List.of(role("ATTENDEE"), role("STAFF")));

        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.existsById(userId)).thenReturn(true);
        ObjectProvider<SystemUserProvider> systemUsers = mock(ObjectProvider.class);
        when(systemUsers.getObject()).thenReturn(mock(SystemUserProvider.class));
        service = new KeycloakAdminServiceImpl(keycloak, userRepository, mock(AuditLogService.class), systemUsers);
        ReflectionTestUtils.setField(service, "realm", "r");
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static RoleRepresentation role(String name) {
        RoleRepresentation r = new RoleRepresentation();
        r.setName(name);
        return r;
    }

    private static void inRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @Test
    @DisplayName("several lookups in one request make one Keycloak call")
    void cachedWithinRequest() {
        inRequest();
        assertThat(service.getUserRoles(userId)).containsExactly("ATTENDEE");
        assertThat(service.getUserRoles(userId)).containsExactly("ATTENDEE");
        assertThat(service.userHasRole(userId, "ATTENDEE")).isTrue();
        verify(realmLevel, times(1)).listEffective();
    }

    @Test
    @DisplayName("a new request asks Keycloak again")
    void notSharedBetweenRequests() {
        inRequest();
        service.getUserRoles(userId);
        inRequest();
        assertThat(service.getUserRoles(userId)).containsExactlyInAnyOrder("ATTENDEE", "STAFF");
        verify(realmLevel, times(2)).listEffective();
    }

    @Test
    @DisplayName("assigning a role in the same request clears the cached roles")
    void assignEvicts() {
        inRequest();
        assertThat(service.getUserRoles(userId)).containsExactly("ATTENDEE");
        service.assignRoleToUser(userId, "STAFF");
        assertThat(service.getUserRoles(userId)).containsExactlyInAnyOrder("ATTENDEE", "STAFF");
        verify(realmLevel).add(any());
    }

    @Test
    @DisplayName("outside a request nothing is cached")
    void noRequestNoCache() {
        service.getUserRoles(userId);
        service.getUserRoles(userId);
        verify(realmLevel, times(2)).listEffective();
    }

    @Test
    @DisplayName("callers get their own copy, so changing it cannot corrupt the cache")
    void returnsCopy() {
        inRequest();
        service.getUserRoles(userId).add("ADMIN");
        assertThat(service.getUserRoles(userId)).containsExactly("ATTENDEE");
    }
}

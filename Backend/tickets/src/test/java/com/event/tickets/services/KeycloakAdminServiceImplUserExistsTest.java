package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.event.tickets.exceptions.KeycloakOperationException;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.impl.KeycloakAdminServiceImpl;
import jakarta.ws.rs.NotFoundException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("KeycloakAdminServiceImpl.userExists")
class KeycloakAdminServiceImplUserExistsTest {

    private Keycloak keycloak;
    private UserResource userResource;
    private KeycloakAdminServiceImpl service;
    private final UUID userId = UUID.randomUUID();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        keycloak = mock(Keycloak.class);
        RealmResource realm = mock(RealmResource.class);
        UsersResource users = mock(UsersResource.class);
        userResource = mock(UserResource.class);
        when(keycloak.realm("r")).thenReturn(realm);
        when(realm.users()).thenReturn(users);
        when(users.get(userId.toString())).thenReturn(userResource);

        service = new KeycloakAdminServiceImpl(
                keycloak, mock(UserRepository.class), mock(AuditLogService.class), mock(ObjectProvider.class));
        ReflectionTestUtils.setField(service, "realm", "r");
    }

    @Test
    @DisplayName("true when Keycloak knows the user")
    void present() {
        when(userResource.toRepresentation()).thenReturn(new org.keycloak.representations.idm.UserRepresentation());
        assertThat(service.userExists(userId)).isTrue();
    }

    @Test
    @DisplayName("false only when Keycloak says the user is not found")
    void notFound() {
        when(userResource.toRepresentation()).thenThrow(new NotFoundException());
        assertThat(service.userExists(userId)).isFalse();
    }

    @Test
    @DisplayName("an outage is an error, not 'user missing'")
    void outageThrows() {
        when(userResource.toRepresentation()).thenThrow(new RuntimeException("connection refused"));
        assertThatThrownBy(() -> service.userExists(userId))
                .isInstanceOf(KeycloakOperationException.class);
    }
}

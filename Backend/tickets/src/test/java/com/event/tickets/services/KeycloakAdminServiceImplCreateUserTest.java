package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.impl.KeycloakAdminServiceImpl;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.idm.UserRepresentation;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("KeycloakAdminServiceImpl.createUser")
class KeycloakAdminServiceImplCreateUserTest {

    private UsersResource users;
    private KeycloakAdminServiceImpl service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        Keycloak keycloak = mock(Keycloak.class);
        RealmResource realm = mock(RealmResource.class);
        users = mock(UsersResource.class);
        when(keycloak.realm("r")).thenReturn(realm);
        when(realm.users()).thenReturn(users);
        service = new KeycloakAdminServiceImpl(
                keycloak, mock(UserRepository.class), mock(AuditLogService.class), mock(ObjectProvider.class));
        ReflectionTestUtils.setField(service, "realm", "r");
    }

    private UserRepresentation createWithName(String name) {
        UUID id = UUID.randomUUID();
        Response created = Response.created(URI.create("http://kc/users/" + id)).build();
        when(users.create(any(UserRepresentation.class))).thenReturn(created);
        when(users.get(id.toString())).thenReturn(mock(UserResource.class));

        service.createUser("a@test.com", "Pw1!pw1!pw", name);

        ArgumentCaptor<UserRepresentation> sent = ArgumentCaptor.forClass(UserRepresentation.class);
        verify(users).create(sent.capture());
        return sent.getValue();
    }

    @Test
    @DisplayName("a two-word name is stored as first and last name")
    void twoWords() {
        UserRepresentation sent = createWithName("Test User");
        assertThat(sent.getFirstName()).isEqualTo("Test");
        assertThat(sent.getLastName()).isEqualTo("User");
    }

    @Test
    @DisplayName("a single word fills both, so Keycloak does not refuse the login")
    void oneWord() {
        UserRepresentation sent = createWithName("Madonna");
        assertThat(sent.getFirstName()).isEqualTo("Madonna");
        assertThat(sent.getLastName()).isEqualTo("Madonna");
    }

    @Test
    @DisplayName("the last word is the last name; extra spaces are ignored")
    void longName() {
        UserRepresentation sent = createWithName("  Mary   Ann  Smith ");
        assertThat(sent.getFirstName()).isEqualTo("Mary Ann");
        assertThat(sent.getLastName()).isEqualTo("Smith");
    }

    @Test
    @DisplayName("a blank name still gives non-empty first and last names")
    void blank() {
        UserRepresentation sent = createWithName("  ");
        assertThat(sent.getFirstName()).isNotBlank();
        assertThat(sent.getLastName()).isNotBlank();
    }
}

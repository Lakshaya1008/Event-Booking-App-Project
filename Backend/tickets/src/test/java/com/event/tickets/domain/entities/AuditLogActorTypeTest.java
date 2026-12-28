package com.event.tickets.domain.entities;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.util.RequestIds;
import com.event.tickets.util.SystemUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

@DisplayName("Who an audit row says acted")
class AuditLogActorTypeTest {

    private static String actorType() {
        User system = new User();
        system.setId(SystemUser.SYSTEM_USER_UUID);
        AuditLog row = AuditLog.builder().action(AuditAction.REGISTRATION_FAILED).actor(system).build();
        row.fillColumns();
        return row.getActorType();
    }

    @Test
    @DisplayName("a visitor's request is not recorded as a background job")
    void visitorRequest() {
        MDC.put(RequestIds.LOG_KEY, "r1");
        try {
            assertThat(actorType()).isEqualTo("USER");
        } finally {
            MDC.remove(RequestIds.LOG_KEY);
        }
    }

    @Test
    @DisplayName("a scheduled job is recorded as one although it has a run id")
    void jobWithRunId() {
        MDC.put(RequestIds.LOG_KEY, "run1");
        MDC.put(RequestIds.JOB_KEY, "invite-expiry");
        try {
            assertThat(actorType()).isEqualTo("SYSTEM_JOB");
        } finally {
            MDC.remove(RequestIds.LOG_KEY);
            MDC.remove(RequestIds.JOB_KEY);
        }
    }

    @Test
    @DisplayName("work with no request behind it is a background job")
    void noRequest() {
        assertThat(actorType()).isEqualTo("SYSTEM_JOB");
    }
}

package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.repositories.AuditLogRepository;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Audit writes must never need a second pooled connection while the caller's transaction is open.
 * The end-to-end proof is ConcurrencyPostgresTest (500 buyers, production pool size), which
 * stalled and failed with the old REQUIRES_NEW-in-place write. These tests pin the mechanism.
 */
@DisplayName("AuditLogService")
class AuditLogServiceTest {

    private AuditLogRepository repository;
    private AuditLogService service;

    @BeforeEach
    void setUp() {
        repository = mock(AuditLogRepository.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new AuditLogService(repository, tm);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static AuditLog log() {
        return AuditLog.builder().action(AuditAction.TICKET_PURCHASED).build();
    }

    @Test
    @DisplayName("outside a transaction: written immediately")
    void noTransaction() {
        AuditLog entry = log();
        service.saveAuditLog(entry);
        verify(repository).save(entry);
    }

    @ParameterizedTest(name = "inside a transaction: nothing written until it ends, then written ({0})")
    @ValueSource(ints = {TransactionSynchronization.STATUS_COMMITTED, TransactionSynchronization.STATUS_ROLLED_BACK})
    void deferredUntilCompletion(int outcome) {
        TransactionSynchronizationManager.initSynchronization();
        AuditLog entry = log();

        service.saveAuditLog(entry);
        verify(repository, never()).save(any());

        var syncs = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        syncs.forEach(s -> s.afterCompletion(outcome));

        assertThat(service.awaitPendingWrites(Duration.ofSeconds(5))).isTrue();
        verify(repository).save(entry);
    }

    @Test
    @DisplayName("a failing write is logged, never thrown to the caller")
    void failureSwallowed() {
        when(repository.save(any())).thenThrow(new RuntimeException("db down"));
        assertThatCode(() -> service.saveAuditLog(log())).doesNotThrowAnyException();
    }
}

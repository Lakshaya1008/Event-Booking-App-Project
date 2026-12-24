package com.event.tickets.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.repositories.AuditLogRepository;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static AuditLog log() {
        return AuditLog.builder().action(AuditAction.TICKET_PURCHASED).build();
    }

    private static AuditLog failureLog() {
        return AuditLog.builder().action(AuditAction.TICKET_PURCHASE_FAILED).build();
    }

    @Test
    @DisplayName("outside a transaction: written immediately")
    void noTransaction() {
        AuditLog entry = log();
        service.saveAuditLog(entry);
        verify(repository).save(entry);
    }

    @Test
    @DisplayName("inside a read-only transaction: written at once on its own, because nothing is saved there")
    void readOnlyTransaction() {
        startTransaction();
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        AuditLog entry = log();

        service.saveAuditLog(entry);

        verify(repository).save(entry);
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
    }

    private void startTransaction() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    private void endTransaction(int outcome) {
        var syncs = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.clearSynchronization();
        syncs.forEach(s -> s.afterCompletion(outcome));
    }

    @Test
    @DisplayName("inside a transaction: saved at once in the caller's transaction, and not again after a commit")
    void savedWithTheAction() {
        startTransaction();
        AuditLog entry = log();

        service.saveAuditLog(entry);
        verify(repository, times(1)).save(entry);

        endTransaction(TransactionSynchronization.STATUS_COMMITTED);
        assertThat(service.awaitPendingWrites(Duration.ofSeconds(2))).isTrue();
        verify(repository, times(1)).save(entry); // nothing queued, nothing to lose after a commit
    }

    @Test
    @DisplayName("inside a transaction that rolls back: the failed attempt is written again afterwards")
    void rolledBackAttemptIsRecorded() {
        startTransaction();
        AuditLog entry = failureLog();

        service.saveAuditLog(entry);
        endTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertThat(service.awaitPendingWrites(Duration.ofSeconds(5))).isTrue();
        var saved = org.mockito.ArgumentCaptor.forClass(AuditLog.class);
        verify(repository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0)).isSameAs(entry); // inside the rolled-back transaction
        AuditLog rewrite = saved.getAllValues().get(1);          // after it: a new entry, not the same object
        assertThat(rewrite).isNotSameAs(entry);
        assertThat(rewrite.getId()).isNull();
        assertThat(rewrite.getAction()).isEqualTo(entry.getAction());
    }

    @Test
    @DisplayName("inside a transaction that rolls back: a success row is not written again")
    void rolledBackSuccessIsNotRecorded() {
        startTransaction();
        AuditLog entry = log();

        service.saveAuditLog(entry);
        endTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertThat(service.awaitPendingWrites(Duration.ofSeconds(2))).isTrue();
        verify(repository, times(1)).save(any(AuditLog.class)); // only the original save, which the rollback undid; no copy
    }

    @Test
    @DisplayName("a failing write is logged, never thrown to the caller")
    void failureSwallowed() {
        when(repository.save(any())).thenThrow(new RuntimeException("db down"));
        assertThatCode(() -> service.saveAuditLog(log())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("lists newest first when the caller asks for no order, and keeps an order that is asked for")
    void newestFirst() {
        // id breaks the tie between rows written in one transaction, so pages do not repeat or skip rows
        Sort newest = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"));
        service.findAll(PageRequest.of(1, 20));
        verify(repository).findAll(PageRequest.of(1, 20, newest));

        Pageable asked = PageRequest.of(0, 5, Sort.by("action"));
        service.findAll(asked);
        verify(repository).findAll(PageRequest.of(0, 5, Sort.by("action").and(Sort.by("id"))));
    }
}

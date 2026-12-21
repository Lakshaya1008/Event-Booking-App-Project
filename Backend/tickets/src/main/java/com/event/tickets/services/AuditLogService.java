package com.event.tickets.services;

import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.repositories.AuditLogRepository;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;

/**
 * Writes and reads audit logs.
 *
 * Audit rows are written in their own transaction so that an audit failure never rolls back the
 * business operation, and so that failed attempts (which roll back) are still recorded.
 *
 * When called inside a transaction, the write is NOT done right away: it is queued and written
 * by a small background writer once that transaction has finished. Writing it right away needs a
 * second pooled connection while the caller still holds its own connection and, often, row locks
 * (purchase, ticket validation). Under load every pooled connection then belongs to a thread
 * waiting for that lock, the lock holder waits for a connection, and the app stalls until the pool
 * timeout. Writing after completion also means rows the audit refers to (a just-created event)
 * are committed by then, so the foreign keys hold.
 */
@Service
@Slf4j
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final TransactionTemplate newTransaction;
    private final ThreadPoolExecutor writer = new ThreadPoolExecutor(
            2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(10_000),
            r -> {
                Thread t = new Thread(r, "audit-writer");
                t.setDaemon(true);
                return t;
            });

    public AuditLogService(AuditLogRepository auditLogRepository,
                           PlatformTransactionManager transactionManager) {
        this.auditLogRepository = auditLogRepository;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Records an audit log. Never throws: an audit failure is logged and does not affect the
     * caller. Inside a transaction the row is written after that transaction commits or rolls back.
     */
    public void saveAuditLog(AuditLog auditLog) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    submit(auditLog);
                }
            });
        } else {
            write(auditLog);
        }
    }

    private void submit(AuditLog auditLog) {
        try {
            writer.execute(() -> write(auditLog));
        } catch (RejectedExecutionException e) {
            log.error("Audit queue full, audit log dropped: action={}", auditLog.getAction());
        }
    }

    private void write(AuditLog auditLog) {
        try {
            newTransaction.executeWithoutResult(status -> auditLogRepository.save(auditLog));
        } catch (Exception e) {
            log.error("Failed to write audit log: action={}, error={}", auditLog.getAction(), e.getMessage());
        }
    }

    /**
     * Waits until every queued audit write has finished. For tests and for shutdown.
     * Returns false if the writes did not finish in time.
     */
    public boolean awaitPendingWrites(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (writer.getQueue().isEmpty() && writer.getActiveCount() == 0) {
                return true;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        writer.shutdown();
        if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
            log.warn("Audit writer did not finish within 10s; {} audit logs not written",
                    writer.getQueue().size());
        }
    }

    /** Returns all audit logs — ADMIN use only. */
    @Transactional(readOnly = true)
    public Page<AuditLog> findAll(Pageable pageable) {
        return auditLogRepository.findAll(pageable);
    }

    /**
     * Returns audit logs for a specific event.
     * Authorization enforced by the caller.
     */
    @Transactional(readOnly = true)
    public Page<AuditLog> findByEventId(UUID eventId, Pageable pageable) {
        return auditLogRepository.findByEventId(eventId, pageable);
    }

    /**
     * Returns audit logs where the actor performed the action.
     * Used for self-service: any user can see their own actions.
     */
    @Transactional(readOnly = true)
    public Page<AuditLog> findByActorId(UUID actorId, Pageable pageable) {
        return auditLogRepository.findByActorId(actorId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> findByTargetUserId(UUID targetUserId, Pageable pageable) {
        return auditLogRepository.findByTargetUserId(targetUserId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> findByAction(AuditAction action, Pageable pageable) {
        return auditLogRepository.findByAction(action, pageable);
    }
}
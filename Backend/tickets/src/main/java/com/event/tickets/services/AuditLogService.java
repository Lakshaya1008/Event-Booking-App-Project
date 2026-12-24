package com.event.tickets.services;

import com.event.tickets.util.RequestIds;
import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.repositories.AuditLogRepository;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
 * Inside a transaction the audit row is saved in THAT transaction, on the caller's own
 * connection. It therefore commits or rolls back together with the action it records: if the
 * action is committed, so is its audit row, and a crash cannot separate them. It also needs no
 * second pooled connection while the caller holds row locks (a separate REQUIRES_NEW write there
 * exhausted the pool under 500 concurrent buyers and stalled the app).
 *
 * A failed attempt is usually recorded and then the caller throws, which rolls the row back with
 * everything else. For failure actions only ({@link #FAILURE_ACTIONS}), a copy is written after
 * the rollback by a small background writer. A rolled-back success row is dropped with its
 * action, so the log never claims something happened that did not. The rewrite is best effort
 * (a crash or a full queue loses it, with an ERROR log); successful actions never depend on it.
 *
 * Outside a transaction the row is written immediately in its own transaction. So is a row saved
 * from a read-only transaction, because nothing is written in one and the row would be lost.
 */
@Service
@Slf4j
public class AuditLogService {

    /** Actions that record a refused or failed attempt, and so must outlive a rollback. */
    private static final Set<AuditAction> FAILURE_ACTIONS = EnumSet.of(
            AuditAction.REGISTRATION_FAILED,
            AuditAction.TICKET_PURCHASE_FAILED,
            AuditAction.FAILED_TICKET_VALIDATION,
            AuditAction.FAILED_INVITE_REDEMPTION,
            AuditAction.APPROVAL_GATE_VIOLATION);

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
     * Records an audit log. Inside a transaction the row is saved with it (see class comment) and,
     * if that transaction rolls back, written again afterwards. Outside one, or inside a read-only
     * one, it is written at once in its own transaction and a failure is only logged.
     */
    public void saveAuditLog(AuditLog auditLog) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            auditLogRepository.save(auditLog);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK && FAILURE_ACTIONS.contains(auditLog.getAction())) {
                            submit(copyWithoutId(auditLog));
                        }
                    }
                });
            }
        } else {
            write(auditLog);
        }
    }

    /**
     * The first save gave the original its generated id. Saving that same object again would look
     * like an update of a row that the rollback removed and fail, so the rewrite is a new entry.
     */
    private static AuditLog copyWithoutId(AuditLog a) {
        return AuditLog.builder()
                .action(a.getAction())
                .actor(a.getActor())
                .targetUser(a.getTargetUser())
                .event(a.getEvent())
                .resourceType(a.getResourceType())
                .resourceId(a.getResourceId())
                .details(a.getDetails())
                .ipAddress(a.getIpAddress())
                .userAgent(a.getUserAgent())
                .build();
    }

    private void submit(AuditLog auditLog) {
        try {
            writer.execute(RequestIds.carry(() -> write(auditLog)));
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
            if (writer.getCompletedTaskCount() >= writer.getTaskCount()) {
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

    /**
     * Newest first unless another order is asked for: the table is partitioned, so without one a page is
     * grouped by class and month. id is always the last key, because rows written in one transaction share
     * a timestamp and pages would otherwise repeat or skip them.
     */
    private static Pageable newestFirst(Pageable asked) {
        if (asked.isUnpaged()) {
            return asked;
        }
        Sort order = asked.getSort().isSorted() ? asked.getSort() : Sort.by(Sort.Direction.DESC, "createdAt");
        return PageRequest.of(asked.getPageNumber(), asked.getPageSize(), order.and(Sort.by("id")));
    }

    /** Returns all audit logs — ADMIN use only. */
    @Transactional(readOnly = true)
    public Page<AuditLog> findAll(Pageable pageable) {
        return auditLogRepository.findAll(newestFirst(pageable));
    }

    /**
     * Returns audit logs for a specific event.
     * Authorization enforced by the caller.
     */
    @Transactional(readOnly = true)
    public Page<AuditLog> findByEventId(UUID eventId, Pageable pageable) {
        return auditLogRepository.findByEventId(eventId, newestFirst(pageable));
    }

    /**
     * Returns audit logs where the actor performed the action.
     * Used for self-service: any user can see their own actions.
     */
    @Transactional(readOnly = true)
    public Page<AuditLog> findByActorId(UUID actorId, Pageable pageable) {
        return auditLogRepository.findByActorId(actorId, newestFirst(pageable));
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> findByTargetUserId(UUID targetUserId, Pageable pageable) {
        return auditLogRepository.findByTargetUserId(targetUserId, newestFirst(pageable));
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> findByAction(AuditAction action, Pageable pageable) {
        return auditLogRepository.findByAction(action, newestFirst(pageable));
    }
}
package com.event.tickets.scheduler;

import com.event.tickets.domain.entities.AuditAction;
import com.event.tickets.domain.entities.AuditLog;
import com.event.tickets.services.AuditLogService;
import com.event.tickets.services.SystemUserProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Deletes job_runs older than 90 days (design Part 15) and writes one audit row saying so. */
@Component
@RequiredArgsConstructor
public class JobRunCleanup {

    private final JdbcTemplate db;
    private final AuditLogService auditLogService;
    private final SystemUserProvider systemUserProvider;

    @Transactional
    public int deleteOldRuns() {
        int deleted = db.update("delete from job_runs where started_at < now() - interval '90 days'");
        auditLogService.saveAuditLog(AuditLog.builder()
                .action(AuditAction.JOB_CLEANUP_RUN)
                .actor(systemUserProvider.getSystemUser())
                .resourceType("JOB_RUNS")
                .details("deleted=" + deleted)
                .build());
        return deleted;
    }
}

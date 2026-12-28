package com.event.tickets.scheduler;

import com.event.tickets.util.RequestIds;
import com.event.tickets.util.Stages;
import java.time.Duration;
import java.util.UUID;
import java.util.function.IntSupplier;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.ClockProvider;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Runs a scheduled job on one server at a time and records the run in job_runs.
 * The job opens its own transaction, so a job that rolls back still leaves its run row.
 */
@Component
@Slf4j
public class JobRunner {

    // shortcut: a server that dies mid-job blocks that job for up to 30 minutes, and a job that takes
    // longer could run twice at once; extend the lock while working when a job gets near that.
    private static final Duration LONGEST_RUN = Duration.ofMinutes(30);

    private final JdbcTemplate db;
    private final LockingTaskExecutor locks;

    public JobRunner(JdbcTemplate db) {
        this.db = db;
        this.locks = new DefaultLockingTaskExecutor(new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder().withJdbcTemplate(db).usingDbTime().build()));
    }

    /** Runs the job unless another server is running it. The job returns how many items it handled. */
    public void run(String name, IntSupplier job) {
        run(name, LONGEST_RUN, job);
    }

    /** As above, for a job that must not stay blocked that long after a crash. */
    public void run(String name, Duration longestRun, IntSupplier job) {
        locks.executeWithLock((Runnable) () -> runAndRecord(name, job),
                new LockConfiguration(ClockProvider.now(), name, longestRun, Duration.ZERO));
    }

    private void runAndRecord(String name, IntSupplier job) {
        UUID runId = UUID.randomUUID();
        MDC.put(RequestIds.LOG_KEY, runId.toString());
        MDC.put(RequestIds.JOB_KEY, name);
        try {
            db.update("insert into job_runs (run_id, job_name) values (?, ?)", runId, name);
            Integer items = null;
            try {
                items = Stages.run(name, "", job::getAsInt);
            } catch (RuntimeException e) {
                log.error("Job {} failed", name, e);
            }
            db.update("update job_runs set finished_at = clock_timestamp(), outcome = ?, item_count = ? where run_id = ?",
                    items == null ? "FAILED" : "SUCCESS", items, runId);
        } finally {
            MDC.remove(RequestIds.LOG_KEY);
            MDC.remove(RequestIds.JOB_KEY);
        }
    }
}

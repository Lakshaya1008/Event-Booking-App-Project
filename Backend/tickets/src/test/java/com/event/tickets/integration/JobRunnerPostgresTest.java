package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.scheduler.JobRunCleanup;
import com.event.tickets.scheduler.JobRunner;
import com.event.tickets.services.ApprovalService;
import com.event.tickets.services.EmailService;
import com.event.tickets.services.KeycloakAdminService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DisplayName("Scheduled jobs on real PostgreSQL")
class JobRunnerPostgresTest extends PostgresIntegrationTest {

    @Autowired private JdbcTemplate db;
    @Autowired private JobRunner jobRunner;
    @Autowired private JobRunCleanup cleanup;
    @Autowired private ApprovalService approvalService;
    @Autowired private UserRepository userRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    // the same two mocks as AuditRollbackPostgresTest, so both share one application context
    @MockitoBean private KeycloakAdminService keycloakAdminService;
    @MockitoBean private EmailService emailService;

    private final String job = "test-" + UUID.randomUUID();

    private List<Map<String, Object>> runs() {
        return db.queryForList("select outcome, item_count from job_runs where job_name = ? order by started_at", job);
    }

    @Test
    @DisplayName("two servers starting the same job at once run it once")
    void runsOnce() throws Exception {
        JobRunner otherServer = new JobRunner(db);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger executions = new AtomicInteger();

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> jobRunner.run(job, () -> {
            executions.incrementAndGet();
            started.countDown();
            try {
                finish.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return 3;
        }));
        try {
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();
            otherServer.run(job, executions::incrementAndGet);
        } finally {
            finish.countDown();
        }
        first.get(30, TimeUnit.SECONDS);

        assertThat(executions).hasValue(1);
        assertThat(runs()).containsExactly(Map.of("outcome", "SUCCESS", "item_count", 3));
    }

    @Test
    @DisplayName("a lock left by a server that died is taken over once it has expired")
    void expiredLock() {
        db.update("""
                insert into shedlock (name, lock_until, locked_at, locked_by)
                values (?, timezone('utc', now()) - interval '1 second', timezone('utc', now()) - interval '1 hour', 'dead')""",
                job);
        jobRunner.run(job, () -> 1);
        assertThat(runs()).hasSize(1);
    }

    @Test
    @DisplayName("a failing job is recorded as FAILED, its work is rolled back and it can run again")
    void failingJob() {
        jobRunner.run(job, () -> new TransactionTemplate(transactionManager).execute(tx -> {
            db.update("insert into integration_cursors (name) values (?)", job);
            throw new IllegalStateException("test failure");
        }));

        assertThat(runs()).singleElement().satisfies(run -> {
            assertThat(run.get("outcome")).isEqualTo("FAILED");
            assertThat(run.get("item_count")).isNull();
        });
        assertThat(db.queryForObject("select count(*) from integration_cursors where name = ?", Integer.class, job))
                .isZero();

        jobRunner.run(job, () -> 0);
        assertThat(runs()).hasSize(2);
    }

    @Test
    @DisplayName("cleanup deletes only runs older than 90 days and leaves one audit row from a job")
    void cleanup() {
        for (int days : new int[] {89, 91}) {
            db.update("insert into job_runs (run_id, job_name, started_at) values (?, ?, now() - make_interval(days => ?))",
                    UUID.randomUUID(), job + "-" + days, days);
        }

        jobRunner.run(job, cleanup::deleteOldRuns);

        assertThat(db.queryForList("select job_name from job_runs where job_name like ?", String.class, job + "-%"))
                .containsExactly(job + "-89");
        String runId = db.queryForObject("select run_id::text from job_runs where job_name = ?", String.class, job);
        assertThat(db.queryForList("select action || ' ' || actor_type from audit_log where operation_id = ?",
                String.class, runId)).containsExactly("JOB_CLEANUP_RUN SYSTEM_JOB");
    }

    @Test
    @DisplayName("a Keycloak retry that fails for one user is recorded as FAILED but keeps the others' result")
    void keycloakRetry() {
        User works = waitingForKeycloak();
        User fails = waitingForKeycloak();
        doThrow(new IllegalStateException("Keycloak down")).when(keycloakAdminService).activateUser(fails.getId());
        try {
            jobRunner.run(job, approvalService::retryKeycloakSync);

            assertThat(runs()).singleElement().satisfies(run -> assertThat(run.get("outcome")).isEqualTo("FAILED"));
            assertThat(userRepository.findById(works.getId()).orElseThrow().isKeycloakSyncPending()).isFalse();
            assertThat(userRepository.findById(fails.getId()).orElseThrow().isKeycloakSyncPending()).isTrue();
        } finally {
            userRepository.deleteAll(List.of(works, fails));
        }
    }

    private User waitingForKeycloak() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setName("waiting");
        user.setEmail("waiting-" + UUID.randomUUID() + "@test.com");
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        user.setKeycloakSyncPending(true);
        return userRepository.save(user);
    }
}

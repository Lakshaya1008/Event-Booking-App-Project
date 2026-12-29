package com.event.tickets.scheduler;

import com.event.tickets.config.SharedRateLimits;
import com.event.tickets.services.ApprovalService;
import com.event.tickets.services.EventService;
import com.event.tickets.services.InviteCodeService;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every scheduled job, each on one server at a time. All but the email one first run 5 minutes after startup. */
@Component
@RequiredArgsConstructor
public class ScheduledJobs {

    private final JobRunner jobRunner;
    private final InviteCodeService inviteCodeService;
    private final ApprovalService approvalService;
    private final EventService eventService;
    private final JobRunCleanup jobRunCleanup;
    private final EmailSender emailSender;
    private final SharedRateLimits sharedRateLimits;

    // looks first, so job_runs gets a row only when there was something to send
    @Scheduled(
            initialDelayString = "${app.scheduler.email-initial-delay-ms:10000}",
            fixedDelayString = "${app.scheduler.email-delay-ms:5000}")
    void sendEmails() {
        if (emailSender.hasDue()) {
            jobRunner.run("email-send", EmailSender.CLAIM, emailSender::sendDue);
        }
    }

    @Scheduled(
            fixedRateString = "${app.scheduler.invite-expiry-rate-ms:900000}",
            initialDelayString = "${app.scheduler.invite-expiry-delay-ms:300000}")
    void expireInvites() {
        jobRunner.run("invite-expiry", inviteCodeService::markExpiredCodes);
    }

    @Scheduled(initialDelay = 5, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void retryKeycloakSync() {
        jobRunner.run("keycloak-sync-retry", approvalService::retryKeycloakSync);
    }

    @Scheduled(initialDelay = 5, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    void completePastEvents() {
        jobRunner.run("event-completion", eventService::autoCompleteExpiredEvents);
    }

    @Scheduled(initialDelay = 5, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
    void deleteOldJobRuns() {
        jobRunner.run("job-run-cleanup", jobRunCleanup::deleteOldRuns);
    }

    @Scheduled(initialDelay = 5, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    void deleteExpiredRateLimits() {
        jobRunner.run("rate-limit-cleanup", sharedRateLimits::removeExpired);
    }
}

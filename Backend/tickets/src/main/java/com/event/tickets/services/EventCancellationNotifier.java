package com.event.tickets.services;

import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Sends event cancellation emails in the background.
 *
 * Lives in its own bean so that @Async goes through the Spring proxy; an @Async method
 * called from inside the same class runs synchronously. Requires @EnableAsync.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EventCancellationNotifier {

    public record Recipient(String email, String name) {}

    private final EmailService emailService;

    @Async
    public void notifyBuyers(List<Recipient> recipients, String eventName) {
        int sent = 0;
        for (Recipient recipient : recipients) {
            try {
                emailService.sendEventCancellationEmail(recipient.email(), recipient.name(), eventName);
                sent++;
            } catch (Exception e) {
                log.error("Failed to send cancellation email to {}: {}", recipient.email(), e.getMessage());
            }
        }
        log.info("Cancellation emails for '{}': {} of {} sent", eventName, sent, recipients.size());
    }
}

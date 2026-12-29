package com.event.tickets.scheduler;

import com.event.tickets.services.EmailType;
import com.event.tickets.util.EmailTemplates;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

/** Sends what is waiting in email_outbox: to the log, to Mailpit or through Brevo (app.mail.mode). */
@Component
@Slf4j
public class EmailSender {

    public enum Mode { LOG, MAILPIT, BREVO }

    /** How long a claim lasts. A run stops well before it, so no other server takes a row still being sent. */
    public static final Duration CLAIM = Duration.ofMinutes(10);
    private static final Duration LONGEST_BATCH = Duration.ofMinutes(7);
    private static final int BATCH = 50;
    private static final Duration ACCOUNT_REFUSED_WAIT = Duration.ofMinutes(15);
    private static final List<Duration> RETRY_AFTER = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6));
    private static final Pattern ADDRESS = Pattern.compile("[^@\\s,;<>]+@[^@\\s,;<>]+\\.[^@\\s,;<>]+");
    // how Mailpit and Brevo word a refusal of the recipient, as opposed to anything else wrong with the request
    private static final Pattern REFUSED_RECIPIENT = Pattern.compile("(?i)invalid to address|valid in to\\b");
    private static final String DUE = "recipient_email is not null and ((status = 'PENDING' and next_attempt_at <= now())"
            + " or (status = 'SENDING' and claimed_until < now()))";
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Queued(UUID id, EmailType type, String recipient, String payload, int attempts) {
    }

    private final JdbcTemplate db;
    private final RestTemplate http;
    private final String serverId = UUID.randomUUID().toString();

    @Value("${app.mail.mode}")
    private Mode mode;
    @Value("${app.mail.mailpit-url:http://127.0.0.1:8025}")
    private String mailpitUrl;
    @Value("${app.brevo.api-key}")
    private String apiKey;
    @Value("${app.mail.from-email}")
    private String fromEmail;
    @Value("${app.mail.from-name}")
    private String fromName;
    @Value("${app.mail.support-email:}")
    private String supportEmail;
    @Value("${app.web-url:http://localhost:3000}")
    private String webUrl;

    public EmailSender(JdbcTemplate db, RestTemplate http) {
        this.db = db;
        this.http = http;
    }

    @PostConstruct
    void requireMode() {
        // an empty MAIL_MODE turns into null, which would be treated as brevo
        Objects.requireNonNull(mode, "MAIL_MODE must be log, mailpit or brevo");
    }

    public boolean hasDue() {
        return Boolean.TRUE.equals(db.queryForObject(
                "select exists (select 1 from email_outbox where " + DUE + ")", Boolean.class));
    }

    /** Claims up to a batch of due emails, skipping rows another server holds, and sends them. */
    public int sendDue() {
        List<Queued> claimed = new ArrayList<>(db.query(
                "update email_outbox set status = 'SENDING', claimed_by = ?,"
                        + " claimed_until = now() + make_interval(secs => ?)"
                        + " where id in (select id from email_outbox where " + DUE
                        + " order by priority, next_attempt_at limit " + BATCH + " for update skip locked)"
                        + " returning id, type, recipient_email, payload, attempts",
                (row, n) -> new Queued(row.getObject("id", UUID.class), EmailType.valueOf(row.getString("type")),
                        row.getString("recipient_email"), row.getString("payload"), row.getInt("attempts")),
                serverId, CLAIM.toSeconds()));
        claimed.sort(Comparator.comparingInt(email -> email.type().priority()));

        long stopAt = System.nanoTime() + LONGEST_BATCH.toNanos();
        int sent = 0;
        for (Queued email : claimed) {
            if (System.nanoTime() > stopAt) {
                release(email, Duration.ZERO);
                continue;
            }
            try {
                if (!ADDRESS.matcher(email.recipient()).matches()) {
                    finish(email, "DEAD", null, "INVALID_ADDRESS");
                    continue;
                }
                finish(email, "SENT", deliver(email), null);
                sent++;
            } catch (HttpClientErrorException.TooManyRequests e) {
                // wait as long as asked; being told to slow down is not a failed attempt
                releaseFrom(claimed, email, askedWait(e));
                break;
            } catch (HttpClientErrorException.BadRequest e) {
                if (REFUSED_RECIPIENT.matcher(e.getResponseBodyAsString()).find()) {
                    finish(email, "DEAD", null, "INVALID_ADDRESS");
                } else {
                    retryLater(email, "HTTP_400");
                }
            } catch (HttpClientErrorException e) {
                int status = e.getStatusCode().value();
                // bad key, no credits, account blocked: not this email's fault, so no attempt is counted
                if (status == 401 || status == 402 || status == 403) {
                    log.error("The mail provider refused the account (HTTP {}), emails are waiting", status);
                    releaseFrom(claimed, email, ACCOUNT_REFUSED_WAIT);
                    break;
                }
                retryLater(email, "HTTP_" + status);
            } catch (RuntimeException e) {
                retryLater(email, e.getClass().getSimpleName());
            }
        }
        return sent;
    }

    /** Returns the provider's message id. Addresses never go to the log. */
    private String deliver(Queued email) {
        @SuppressWarnings("unchecked")
        Map<String, String> data = JSON.readValue(email.payload(), Map.class);
        EmailTemplates.Mail mail = EmailTemplates.render(email.type(), data, fromName, webUrl, supportEmail);
        if (mode == Mode.LOG) {
            log.info("Email not sent (mail mode is log): type={}, id={}", email.type(), email.id());
            return null;
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String url;
        Map<String, Object> body;
        String idField;
        if (mode == Mode.MAILPIT) {
            url = mailpitUrl + "/api/v1/send";
            idField = "ID";
            body = new java.util.HashMap<>(Map.of(
                    "From", Map.of("Email", fromEmail, "Name", fromName),
                    "To", List.of(Map.of("Email", email.recipient(), "Name", data.get("name"))),
                    "Subject", mail.subject(), "HTML", mail.html(), "Text", mail.text()));
            if (!supportEmail.isBlank()) {
                body.put("ReplyTo", List.of(Map.of("Email", supportEmail)));
            }
        } else {
            url = "https://api.brevo.com/v3/smtp/email";
            idField = "messageId";
            headers.set("api-key", apiKey);
            body = new java.util.HashMap<>(Map.of(
                    "sender", Map.of("email", fromEmail, "name", fromName),
                    "to", List.of(Map.of("email", email.recipient(), "name", data.get("name"))),
                    "subject", mail.subject(), "htmlContent", mail.html(), "textContent", mail.text()));
            if (!supportEmail.isBlank()) {
                body.put("replyTo", Map.of("email", supportEmail));
            }
        }
        Map<?, ?> answer = http.postForObject(url, new HttpEntity<>(body, headers), Map.class);
        Object messageId = answer == null ? null : answer.get(idField);
        return messageId == null ? null : messageId.toString();
    }

    private static Duration askedWait(HttpClientErrorException e) {
        HttpHeaders headers = e.getResponseHeaders();
        String seconds = headers == null ? null : headers.getFirst("x-sib-ratelimit-reset");
        return seconds != null && seconds.matches("\\d{1,6}")
                ? Duration.ofSeconds(Long.parseLong(seconds))
                : Duration.ofMinutes(1);
    }

    private void finish(Queued email, String status, String providerId, String errorCode) {
        db.update("update email_outbox set status = ?, attempts = attempts + 1, provider_message_id = ?,"
                        + " last_error_code = ?, sent_at = case when ? = 'SENT' then now() end,"
                        + " claimed_by = null, claimed_until = null where id = ? and claimed_by = ?",
                status, providerId, errorCode, status, email.id(), serverId);
    }

    private void retryLater(Queued email, String errorCode) {
        String code = errorCode.substring(0, Math.min(errorCode.length(), 50));
        if (email.attempts() >= RETRY_AFTER.size()) {
            log.error("Email is dead after {} attempts: type={}, id={}, error={}",
                    email.attempts() + 1, email.type(), email.id(), code);
            finish(email, "DEAD", null, code);
            return;
        }
        log.warn("Email failed, will retry: type={}, id={}, error={}", email.type(), email.id(), code);
        db.update("update email_outbox set status = 'PENDING', attempts = attempts + 1, last_error_code = ?,"
                        + " next_attempt_at = now() + make_interval(secs => ?), claimed_by = null,"
                        + " claimed_until = null where id = ? and claimed_by = ?",
                code, RETRY_AFTER.get(email.attempts()).toSeconds(), email.id(), serverId);
    }

    private void releaseFrom(List<Queued> claimed, Queued first, Duration wait) {
        claimed.subList(claimed.indexOf(first), claimed.size()).forEach(email -> release(email, wait));
    }

    private void release(Queued email, Duration wait) {
        db.update("update email_outbox set status = 'PENDING', next_attempt_at = now() + make_interval(secs => ?),"
                        + " claimed_by = null, claimed_until = null where id = ? and claimed_by = ?",
                wait.toSeconds(), email.id(), serverId);
    }
}

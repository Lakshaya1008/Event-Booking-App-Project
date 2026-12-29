package com.event.tickets.util;

import com.event.tickets.services.EmailType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.util.HtmlUtils;

/** The wording and the one layout of every app email, as HTML and as plain text. */
public final class EmailTemplates {

    public record Mail(String subject, String html, String text) {
    }

    private EmailTemplates() {
    }

    public static Mail render(EmailType type, Map<String, String> data, String brand, String webUrl,
                              String supportEmail) {
        String event = data.get("event");
        String subject;
        String why;
        String button = null;
        String path = null;
        List<String> lines = new ArrayList<>();
        switch (type) {
            case REGISTRATION -> {
                boolean pending = Boolean.parseBoolean(data.get("pendingApproval"));
                subject = pending ? "Your registration is waiting for approval" : "Your account is ready";
                lines.add(pending
                        ? "Thanks for registering. An admin has to approve your account before you can use it."
                        : "Your account is ready. You can sign in and browse events.");
                if (pending) {
                    lines.add("We'll email you when it has been reviewed.");
                } else {
                    button = "Browse events";
                    path = "/";
                }
                why = "You're getting this because this address was used to register.";
            }
            case ACCOUNT_APPROVED -> {
                subject = "Your account has been approved";
                lines.add("Your account has been approved. You can sign in now.");
                button = "Sign in";
                path = "/";
                why = "You're getting this because you registered and an admin reviewed your account.";
            }
            case ACCOUNT_REJECTED -> {
                subject = "Your registration was not approved";
                lines.add("Your registration was not approved.");
                lines.add("Reason: " + data.getOrDefault("reason", "No reason provided"));
                why = "You're getting this because you registered and an admin reviewed your account.";
            }
            case TICKET_CONFIRMATION -> {
                subject = "Ticket confirmed: " + event;
                lines.add("Your tickets are confirmed.");
                addEvent(lines, data);
                lines.add("Tickets: " + data.get("quantity") + " x " + data.get("ticketType"));
                lines.add("Amount paid: " + rupees(new BigDecimal(data.get("paid"))));
                lines.add("Reference: " + data.get("reference"));
                button = "View my tickets";
                path = "/dashboard/tickets";
                why = "You're getting this because you booked tickets.";
            }
            case EVENT_CANCELLED -> {
                subject = "Event cancelled: " + event;
                lines.add("This event has been cancelled, and so has your ticket.");
                addEvent(lines, data);
                lines.add("If a refund applies, it follows the refund policy.");
                button = "View my tickets";
                path = "/dashboard/tickets";
                why = "You're getting this because you had a ticket for this event.";
            }
            case STAFF_ASSIGNED -> {
                subject = "You're on staff: " + event;
                lines.add(data.containsKey("date")
                        ? "You're on staff for " + data.get("date") + "."
                        : "You're on staff for an event.");
                addEvent(lines, data);
                button = "Open the scanner";
                path = "/dashboard/validate-qr";
                why = "You're getting this because you were added to the staff of this event.";
            }
            default -> throw new IllegalStateException("No wording for " + type);
        }
        String greeting = "Hello " + data.get("name") + ",";
        String help = supportEmail.isBlank() ? null : "Need help? Write to " + supportEmail + ".";
        String link = button == null ? null : webUrl + path;

        StringBuilder text = new StringBuilder(greeting).append("\n\n").append(String.join("\n", lines));
        if (link != null) {
            text.append("\n\n").append(button).append(": ").append(link);
        }
        text.append("\n\n").append(why);
        if (help != null) {
            text.append('\n').append(help);
        }
        text.append('\n').append(brand).append('\n');
        return new Mail(subject.replaceAll("[\\r\\n]+", " "),
                html(brand, greeting, lines, button, link, why, help), text.toString());
    }

    private static void addEvent(List<String> lines, Map<String, String> data) {
        lines.add("Event: " + data.get("event"));
        if (data.containsKey("date")) {
            lines.add("When: " + data.get("date") + ", " + data.get("time"));
        }
        if (data.containsKey("venue")) {
            lines.add("Where: " + data.get("venue"));
        }
    }

    // Colours and type from the Calvori style note. Inline styles: mail apps drop style sheets.
    private static String html(String brand, String greeting, List<String> lines, String button, String link,
                               String why, String help) {
        StringBuilder body = new StringBuilder(paragraph(greeting, "16px", "#0B0B10"));
        lines.forEach(line -> body.append(paragraph(line, "16px", "#0B0B10")));
        if (link != null) {
            body.append("<p style=\"margin:24px 0\"><a href=\"").append(escape(link))
                    .append("\" style=\"display:inline-block;padding:13px 24px;background:#1F2F5C;color:#FFFEFA;")
                    .append("text-decoration:none;border-radius:6px\">").append(escape(button)).append("</a></p>");
        }
        body.append(paragraph(why, "13px", "#44444F"));
        if (help != null) {
            body.append(paragraph(help, "13px", "#44444F"));
        }
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head>"
                + "<body style=\"margin:0;padding:24px 12px;background:#FAFAF7;"
                + "font-family:Archivo,Arial,Helvetica,sans-serif;line-height:1.5\">"
                + "<div style=\"max-width:560px;margin:0 auto;background:#FFFEFA;border:1px solid #DDDDDB\">"
                + "<div style=\"background:#0B1020;color:#FFFEFA;padding:16px 24px;font-size:20px;font-weight:bold\">"
                + escape(brand) + "</div><div style=\"padding:24px\">" + body + "</div></div></body></html>";
    }

    private static String paragraph(String words, String size, String colour) {
        return "<p style=\"margin:0 0 12px;font-size:" + size + ";color:" + colour + "\">" + escape(words) + "</p>";
    }

    private static String escape(String words) {
        return HtmlUtils.htmlEscape(words, "UTF-8");
    }

    /** ₹1,35,000.00: three digits, then twos. The JDK's formats cannot group like this. */
    static String rupees(BigDecimal amount) {
        String[] parts = amount.setScale(2, RoundingMode.HALF_UP).toPlainString().split("\\.");
        String grouped = parts[0].replaceAll("(\\d)(?=(\\d\\d)*\\d{3}$)", "$1,");
        return "₹" + grouped + "." + parts[1];
    }
}

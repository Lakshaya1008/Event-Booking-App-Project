package com.event.tickets.domain.entities;

/**
 * Audit Action Enum
 *
 * Defines all auditable actions in the system.
 * Immutable - actions are append-only to audit log.
 */
public enum AuditAction {
    // Category and retention class must match the audit_actions table (a test checks).
    // Registration Operations
    REGISTRATION_ATTEMPT("SECURITY"),
    REGISTRATION_SUCCESS("SECURITY"),
    REGISTRATION_FAILED("SECURITY", "FAILED"),

    // Approval Gate Operations
    USER_APPROVED("SECURITY"),
    USER_REJECTED("SECURITY"),
    APPROVAL_GATE_VIOLATION("SECURITY", "FAILED", "DENIED"),

    // Role Management
    ROLE_ASSIGNED("SECURITY"),
    ROLE_REVOKED("SECURITY"),

    // Admin Promotion (high-severity — ADMIN granted via invite code)
    ADMIN_ROLE_GRANTED_VIA_INVITE("SECURITY"),

    // Event Staff Management
    STAFF_ASSIGNED("SECURITY"),
    STAFF_REMOVED("SECURITY"),

    // Invite Code Operations
    INVITE_CREATED("SECURITY"),
    INVITE_REDEEMED("SECURITY"),
    INVITE_REVOKED("SECURITY"),

    // Event Operations
    EVENT_CREATED("BUSINESS"),
    EVENT_UPDATED("BUSINESS"),
    EVENT_DELETED("BUSINESS"),
    EVENT_CANCELLED("BUSINESS"),

    // Scheduled jobs
    JOB_CLEANUP_RUN("BUSINESS"),

    // Ticket Operations
    TICKET_VALIDATED("ACCESS"),
    TICKET_PURCHASED("MONEY"),
    TICKET_PURCHASE_FAILED("MONEY", "FAILED"),
    TICKET_CANCELLED_BY_EVENT("BUSINESS"),

    // Organizer self-purchase (flagged for audit visibility)
    ORGANIZER_SELF_PURCHASE("MONEY"),

    // QR Code Operations (READ-ONLY EXPORTS)
    QR_CODE_VIEWED("ACCESS"),
    QR_CODE_DOWNLOADED_PNG("ACCESS"),
    QR_CODE_DOWNLOADED_PDF("ACCESS"),

    // Report Exports (READ-ONLY)
    SALES_REPORT_EXPORTED("ACCESS"),

    // Validation Failures
    FAILED_TICKET_VALIDATION("ACCESS", "FAILED"),
    FAILED_INVITE_REDEMPTION("SECURITY", "FAILED");

    private final String category;
    private final String retention;
    private final String outcome;

    AuditAction(String category) {
        this(category, category, "SUCCESS");
    }

    /** A refused or failed attempt: kept one year whatever its category. */
    AuditAction(String category, String retention) {
        this(category, retention, "FAILED");
    }

    AuditAction(String category, String retention, String outcome) {
        this.category = category;
        this.retention = retention;
        this.outcome = outcome;
    }

    public String category() { return category; }

    public String retention() { return retention; }

    public String outcome() { return outcome; }
}
package com.event.tickets.domain.entities;

import jakarta.persistence.Column;
import com.event.tickets.util.RequestIds;
import com.event.tickets.util.SystemUser;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.NotFound;
import org.hibernate.annotations.NotFoundAction;
import org.hibernate.annotations.SourceType;
import org.slf4j.MDC;

@Entity
@Table(name = "audit_log")
// IP and browser live in their own short-lived table (design Part 10 section 5).
@SecondaryTable(name = "audit_security_meta", pkJoinColumns = @PrimaryKeyJoinColumn(name = "audit_id"))
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLog {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "action", nullable = false, length = 50)
  @Enumerated(EnumType.STRING)
  private AuditAction action;

  // The table has no foreign keys: a row outlives the users and event it names.
  @ManyToOne
  @NotFound(action = NotFoundAction.IGNORE)
  @JoinColumn(name = "actor_id")
  private User actor;

  @ManyToOne
  @NotFound(action = NotFoundAction.IGNORE)
  @JoinColumn(name = "target_user_id")
  private User targetUser;

  @ManyToOne
  @NotFound(action = NotFoundAction.IGNORE)
  @JoinColumn(name = "event_id")
  private Event event;

  @Column(name = "resource_type", length = 50)
  private String resourceType;

  @Column(name = "resource_id")
  private UUID resourceId;

  @Column(name = "details", length = 1000)
  private String details;

  @Column(table = "audit_security_meta", name = "ip_address", length = 45)
  private String ipAddress;

  @Column(table = "audit_security_meta", name = "user_agent", length = 255)
  private String userAgent;

  @CreationTimestamp(source = SourceType.DB)
  @Column(name = "occurred_at", nullable = false, updatable = false)
  private Instant createdAt;

  // The next columns follow from the action and the request; fillColumns sets them.
  @Column(name = "category", nullable = false, length = 10)
  private String category;

  @Column(name = "retention_class", nullable = false, length = 10)
  private String retentionClass;

  @Column(name = "outcome", nullable = false, length = 10)
  private String outcome;

  @Column(name = "actor_type", nullable = false, length = 15)
  private String actorType;

  @Column(name = "operation_id", length = 64)
  private String operationId;

  /**
   * The client address and user agent come from request headers, and details often holds an
   * exception message. A value longer than its column would fail the insert, and that insert now
   * shares the transaction of the action it records, so it would fail that action too.
   */
  @PrePersist
  void fillColumns() {
    category = action.category();
    retentionClass = action.retention();
    outcome = action.outcome();
    operationId = cut(MDC.get(RequestIds.LOG_KEY), 64);
    // The system user also stands in for a visitor who has no account yet, so only work with no
    // request behind it, or done by JobRunner, is a job.
    boolean job = (operationId == null || MDC.get(RequestIds.JOB_KEY) != null)
        && actor != null && SystemUser.SYSTEM_USER_UUID.equals(actor.getId());
    actorType = job ? "SYSTEM_JOB" : "USER";
    if (!"SECURITY".equals(category)) {
      ipAddress = null;
      userAgent = null;
    }
    resourceType = cut(resourceType, 50);
    details = cut(details, 1000);
    ipAddress = cut(ipAddress, 45);
    userAgent = cut(userAgent, 255);
  }

  private static String cut(String value, int max) {
    return value != null && value.length() > max ? value.substring(0, max) : value;
  }
}

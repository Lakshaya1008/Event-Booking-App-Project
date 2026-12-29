package com.event.tickets.domain.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Audit Log Response DTO
 *
 * Immutable view of audit log entry.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLogDto {

    private UUID id;
    private String action;
    @Schema(nullable = true)
    private String actorName;
    @Schema(nullable = true)
    private UUID actorId;
    @Schema(nullable = true)
    private String targetUserName;
    @Schema(nullable = true)
    private UUID targetUserId;
    @Schema(nullable = true)
    private String eventName;
    @Schema(nullable = true)
    private UUID eventId;
    @Schema(nullable = true)
    private String resourceType;
    @Schema(nullable = true)
    private UUID resourceId;
    @Schema(nullable = true)
    private String details;
    private Instant createdAt;
}
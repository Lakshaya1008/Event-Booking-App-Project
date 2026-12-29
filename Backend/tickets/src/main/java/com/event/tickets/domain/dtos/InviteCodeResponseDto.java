package com.event.tickets.domain.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InviteCodeResponseDto {

    private UUID id;
    private String code;
    private String roleName;
    @Schema(nullable = true)
    private UUID eventId;
    @Schema(nullable = true)
    private String eventName;
    private String status;

    /** Display name of the user who generated this code. */
    private String createdBy;

    private UUID createdByUserId;

    private Instant createdAt;
    private Instant expiresAt;

    @Schema(nullable = true)
    private String redeemedBy;
    @Schema(nullable = true)
    private Instant redeemedAt;

    @Schema(nullable = true)
    private Instant revokedAt;

    @Schema(nullable = true)
    private String revokedReason;
}
package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.TicketValidationStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TicketValidationResponseDto {
    private UUID ticketId;
    private TicketValidationStatusEnum status;

    /** ID of the staff member / organizer who scanned this ticket. */
    @Schema(nullable = true)
    private UUID validatedById;

    /** Display name of the scanner — useful for the frontend without a second request. */
    @Schema(nullable = true)
    private String validatedByName;

    /** When this validation record was created. */
    private Instant validatedAt;
}

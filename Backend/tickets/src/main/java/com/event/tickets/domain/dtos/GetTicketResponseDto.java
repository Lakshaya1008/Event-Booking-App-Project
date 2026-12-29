package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.TicketStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GetTicketResponseDto {
    private UUID id;
    private TicketStatusEnum status;
    private BigDecimal price;          // ticket type base price
    @Schema(nullable = true)
    private BigDecimal pricePaid;      // actual amount charged (after discount)
    @Schema(nullable = true)
    private BigDecimal originalPrice;  // base price at time of purchase (snapshot)
    @Schema(nullable = true)
    private BigDecimal discountApplied; // discount amount (0 if none)
    @Schema(nullable = true)
    private String description;
    private String ticketTypeName;
    private String eventName;
    private String eventVenue;
    @Schema(nullable = true)
    private Instant eventStart;
    @Schema(nullable = true)
    private Instant eventEnd;
}
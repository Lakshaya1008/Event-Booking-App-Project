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
public class ListTicketResponseDto {
  private UUID id;
  private TicketStatusEnum status;
  private ListTicketTicketTypeResponseDto ticketType;
  private String eventName;
  @Schema(nullable = true)
  private Instant eventStart;
  private Instant createdAt; // when it was bought
  @Schema(nullable = true)
  private BigDecimal pricePaid;
}

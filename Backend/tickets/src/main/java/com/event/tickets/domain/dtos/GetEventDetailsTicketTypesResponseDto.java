package com.event.tickets.domain.dtos;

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
public class GetEventDetailsTicketTypesResponseDto {
    private UUID id;
    private String name;
    private BigDecimal price;
    @Schema(nullable = true)
    private String description;
    @Schema(nullable = true)
    private Integer totalAvailable;
    private Instant createdAt;
    private Instant updatedAt;
}
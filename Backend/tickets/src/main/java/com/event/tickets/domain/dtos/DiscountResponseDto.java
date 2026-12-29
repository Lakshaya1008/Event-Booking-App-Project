package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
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
public class DiscountResponseDto {

    private UUID id;
    private UUID ticketTypeId;
    private String ticketTypeName;
    private DiscountType discountType;
    private BigDecimal value;
    private Instant validFrom;
    private Instant validTo;
    private Boolean active;
    @Schema(nullable = true)
    private String description;

    @Schema(nullable = true)
    private UUID createdBy;

    private Instant createdAt;
    private Instant updatedAt;
}
package com.event.tickets.domain.dtos;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

// No all-args constructor: Jackson would use it and pass null for a missing quantity, losing the default.
@Data
@NoArgsConstructor
public class PurchaseTicketRequestDto {
    @NotNull(message = "Quantity is required")
    @Min(value = 1, message = "Quantity must be at least 1")
    @Max(value = 10, message = "Quantity cannot exceed 10")
    private Integer quantity = 1; // Default to 1 for backward compatibility
}

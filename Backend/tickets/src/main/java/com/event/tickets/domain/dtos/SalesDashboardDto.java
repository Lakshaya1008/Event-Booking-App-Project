package com.event.tickets.domain.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/** Sales of one event; also the source of the Excel sales report. */
public record SalesDashboardDto(
        String eventName,
        int totalTicketsSold,
        BigDecimal totalRevenueBeforeDiscount,
        BigDecimal totalDiscountGiven,
        BigDecimal totalRevenueFinal,
        List<TicketTypeSales> ticketTypeBreakdown) {

    /** totalAvailable and remaining are null when the number of tickets is unlimited. */
    public record TicketTypeSales(
            String ticketTypeName,
            BigDecimal basePrice,
            @Schema(nullable = true) Integer totalAvailable,
            int sold,
            @Schema(nullable = true) Integer remaining,
            BigDecimal revenueBeforeDiscount,
            BigDecimal discountGiven,
            BigDecimal revenueFinal) {
    }
}

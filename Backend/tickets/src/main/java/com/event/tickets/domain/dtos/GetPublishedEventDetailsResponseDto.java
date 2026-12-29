package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.EventStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GetPublishedEventDetailsResponseDto {

    private UUID id;
    private String name;
    @Schema(nullable = true)
    private Instant start;
    @Schema(nullable = true)
    private Instant end;
    private String venue;

    @Schema(nullable = true)
    private Instant salesStart;

    @Schema(nullable = true)
    private Instant salesEnd;

    private EventStatusEnum status;

    private boolean salesOpen;

    private List<GetPublishedEventDetailsTicketTypesResponseDto> ticketTypes = new ArrayList<>();
}
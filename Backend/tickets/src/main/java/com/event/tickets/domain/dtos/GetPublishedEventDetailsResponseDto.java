package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.EventStatusEnum;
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
    private Instant start;
    private Instant end;
    private String venue;

    private Instant salesStart;

    private Instant salesEnd;

    private EventStatusEnum status;

    private boolean salesOpen;

    private List<GetPublishedEventDetailsTicketTypesResponseDto> ticketTypes = new ArrayList<>();
}
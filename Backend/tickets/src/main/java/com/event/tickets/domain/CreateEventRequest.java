package com.event.tickets.domain;

import com.event.tickets.domain.entities.EventStatusEnum;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CreateEventRequest {

    private String name;
    private Instant start;
    private Instant end;
    private String venue;
    private Instant salesStart;
    private Instant salesEnd;
    private EventStatusEnum status;
    private Integer maxCapacity;
    private List<CreateTicketTypeRequest> ticketTypes = new ArrayList<>();
}

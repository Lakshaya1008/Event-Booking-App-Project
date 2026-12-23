package com.event.tickets.domain.dtos;

import com.event.tickets.domain.entities.EventStatusEnum;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ListPublishedEventResponseDto {

    private UUID id;
    private String name;
    private Instant start;
    private Instant end;
    private String venue;

    private Instant salesStart;

    private Instant salesEnd;

    private boolean salesOpen;
}
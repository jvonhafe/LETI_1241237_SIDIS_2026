package com.aisafe.messaging.saga;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AircraftReservationReplyDTO(
        String sagaId,
        String messageId,
        String commandType,      // "T3_RESERVE" ou "T3_RELEASE"
        boolean approved,
        String reason,           // ex.: turnaround < 33 min ou manutencao marcada
        String aircraftRegistration,
        Instant occurredAt
) {}
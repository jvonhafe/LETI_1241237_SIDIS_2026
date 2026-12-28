package com.aisafe.messaging.saga;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AircraftReservationReplyDTO(
        String messageId,
        String sagaId,
        String commandMessageId,
        String step,
        String status,
        String reasonCode,
        String reasonMessage,
        String aircraftRegistration,
        Instant occurredAt
) {}
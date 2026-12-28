package com.aisafe.messaging.saga;

import java.time.Instant;

public record ReserveAircraftCommandDTO(
        String messageId,
        String sagaId,
        String flightReference,
        String aircraftRegistration,
        Instant departureTimeUtc,
        Instant arrivalTimeUtc
) {}
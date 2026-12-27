package com.aisafe.messaging.saga;

import java.time.Instant;

public record ReserveAircraftCommandDTO(
        String sagaId,
        String messageId,
        String aircraftRegistration,
        Instant scheduledDeparture,
        Instant scheduledArrival,
        int minTurnaroundMinutes
) {}
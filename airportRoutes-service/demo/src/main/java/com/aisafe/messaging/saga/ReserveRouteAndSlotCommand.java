package com.aisafe.messaging.saga;

import java.time.Instant;

public record ReserveRouteAndSlotCommand(
        String messageId,
        String sagaId,
        String flightReference,
        Long routeId,
        String aircraftCategory,
        Instant departureTimeUtc
) {
}

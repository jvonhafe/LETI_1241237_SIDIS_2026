package com.aisafe.messaging.saga;

import java.time.Instant;

public record ReserveRouteAndSlotCommandDTO(
        String sagaId,
        String messageId,
        String originIata,
        String destinationIata,
        Instant scheduledDeparture,
        String aircraftCategory
) {}
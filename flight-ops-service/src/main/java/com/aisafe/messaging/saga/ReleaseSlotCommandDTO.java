package com.aisafe.messaging.saga;

import java.time.Instant;

public record ReleaseSlotCommandDTO(
        String sagaId,
        String messageId,
        String originIata,
        Instant scheduledDeparture
) {}
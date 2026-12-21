package com.aisafe.messaging.saga;

public record ReleaseSlotCommand(
        String messageId,
        String sagaId,
        String flightReference,
        String reason
) {
}

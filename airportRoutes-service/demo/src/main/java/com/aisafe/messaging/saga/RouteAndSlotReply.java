package com.aisafe.messaging.saga;

import java.time.Instant;

public record RouteAndSlotReply(
        String messageId,
        String sagaId,
        String commandMessageId,
        String step,          // "T2_RESERVE" ou "T2_RELEASE"
        String status,        // "APPROVED", "REJECTED" ou "RELEASED"
        String reasonCode,    // null se sucesso; ex.: "NIGHT_CURFEW_VIOLATION", "SLOT_UNAVAILABLE", "ROUTE_INACTIVE", "AIRPORT_NOT_CERTIFIED", "ROUTE_NOT_FOUND"
        String reasonMessage,
        String originIata,
        String destinationIata,
        Instant slotHourUtc,
        Long reservationId,
        Instant occurredAt
) {
}

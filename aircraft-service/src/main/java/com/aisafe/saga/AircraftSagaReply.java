package com.aisafe.saga;

import java.time.Instant;
import java.util.UUID;

public record AircraftSagaReply(
        String messageId,
        String sagaId,
        String commandMessageId,
        String step,
        String status,
        String reasonCode,
        String reasonMessage,
        String aircraftRegistration,
        Instant occurredAt
) {
    public static AircraftSagaReply approved(String sagaId, String commandMessageId, String registration) {
        return new AircraftSagaReply(
                UUID.randomUUID().toString(), sagaId, commandMessageId,
                "T3_RESERVE", "APPROVED", null, null, registration, Instant.now()
        );
    }

    public static AircraftSagaReply rejected(String sagaId, String commandMessageId, String registration,
                                             String reasonCode, String reasonMessage) {
        return new AircraftSagaReply(
                UUID.randomUUID().toString(), sagaId, commandMessageId,
                "T3_RESERVE", "REJECTED", reasonCode, reasonMessage, registration, Instant.now()
        );
    }

    public static AircraftSagaReply released(String sagaId, String commandMessageId, String registration) {
        return new AircraftSagaReply(
                UUID.randomUUID().toString(), sagaId, commandMessageId,
                "T3_RELEASE", "RELEASED", null, null, registration, Instant.now()
        );
    }
}
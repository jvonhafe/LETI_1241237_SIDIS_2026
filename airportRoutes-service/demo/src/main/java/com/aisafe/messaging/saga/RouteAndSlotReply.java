package com.aisafe.messaging.saga;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Resposta do T2. commandType, approved e reason resumem step, status e reasonCode no formato que o
 * flight-ops-service lê (contrato Pact D1).
 */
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
        // O contrato exige sempre 3 casas decimais; sem o padrão, o Jackson omite-as quando são 000
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", timezone = "UTC")
        Instant occurredAt
) {

    @JsonProperty
    public String commandType() {
        return step;
    }

    @JsonProperty
    public boolean approved() {
        return "APPROVED".equals(status) || "RELEASED".equals(status);
    }

    @JsonProperty
    public String reason() {
        return reasonCode == null ? null : reasonCode + ": " + reasonMessage;
    }
}

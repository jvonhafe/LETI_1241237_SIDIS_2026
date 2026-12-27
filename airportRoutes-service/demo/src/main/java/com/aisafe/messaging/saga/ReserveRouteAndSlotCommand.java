package com.aisafe.messaging.saga;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;

/**
 * A rota pode vir por routeId ou, como o flight-ops-service envia, por originIata e destinationIata.
 * Se vierem os dois, conta o routeId.
 */
public record ReserveRouteAndSlotCommand(
        String messageId,
        String sagaId,
        String flightReference,   // opcional: o flight-ops-service não o envia
        Long routeId,
        String aircraftCategory,
        @JsonAlias("scheduledDeparture") Instant departureTimeUtc,
        String originIata,
        String destinationIata
) {

    public ReserveRouteAndSlotCommand(String messageId, String sagaId, String flightReference, Long routeId,
                                      String aircraftCategory, Instant departureTimeUtc) {
        this(messageId, sagaId, flightReference, routeId, aircraftCategory, departureTimeUtc, null, null);
    }

    public boolean identifiesRoute() {
        return routeId != null || (hasText(originIata) && hasText(destinationIata));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}

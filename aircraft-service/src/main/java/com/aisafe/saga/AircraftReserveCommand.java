package com.aisafe.saga;

import java.time.Instant;

public record AircraftReserveCommand(
        String messageId,
        String sagaId,
        String flightReference,
        String aircraftRegistration,
        Instant departureTimeUtc,
        Instant arrivalTimeUtc
) {}
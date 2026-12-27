package com.aisafe.saga;

public record AircraftReleaseCommand(
        String messageId,
        String sagaId,
        String aircraftRegistration
) {}
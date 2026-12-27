package com.aisafe.application.dto;

import java.time.Instant;

public record FlightResponseV3DTO(
        String sagaId,
        String flightNumber,
        String originIata,
        String destinationIata,
        String aircraftRegistration,
        Instant scheduledDeparture,
        Instant scheduledArrival,
        FlightStatusV3DTO status
) {}
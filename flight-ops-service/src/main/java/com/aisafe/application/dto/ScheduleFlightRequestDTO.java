package com.aisafe.application.dto;

import java.time.Instant;

public record ScheduleFlightRequestDTO(
        String flightNumber,
        String originIata,
        String destinationIata,
        String aircraftRegistration,
        Instant scheduledDeparture,
        Instant scheduledArrival,
        String aircraftCategory
) {}
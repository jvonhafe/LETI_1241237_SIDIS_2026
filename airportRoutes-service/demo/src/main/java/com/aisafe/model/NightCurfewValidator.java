package com.aisafe.model;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

public final class NightCurfewValidator {

    private NightCurfewValidator() {
    }

    public static boolean isWithinCurfew(Instant departureTimeUtc,
                                         String timeZoneId,
                                         LocalTime curfewStart,
                                         LocalTime curfewEnd) {
        if (curfewStart == null || curfewEnd == null) {
            return false; // aeroporto sem curfew configurado
        }
        if (timeZoneId == null || timeZoneId.isBlank()) {
            throw new IllegalStateException("Airport timezone is required when night curfew is configured.");
        }
        if (curfewStart.equals(curfewEnd)) {
            throw new IllegalStateException("Curfew start and end times cannot be equal.");
        }

        LocalTime localDeparture = departureTimeUtc
                .atZone(ZoneId.of(timeZoneId))
                .toLocalTime();

        if (curfewStart.isAfter(curfewEnd)) {
            // Atravessa a meia-noite (ex.: 23:00 até 06:00)
            return !localDeparture.isBefore(curfewStart) || localDeparture.isBefore(curfewEnd);
        }

        // Dentro do mesmo dia (ex.: 01:00 até 05:00)
        return !localDeparture.isBefore(curfewStart) && localDeparture.isBefore(curfewEnd);
    }
}

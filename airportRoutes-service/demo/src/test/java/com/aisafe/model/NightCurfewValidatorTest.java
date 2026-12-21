package com.aisafe.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

class NightCurfewValidatorTest {

    @Test
    void returnsFalseWhenCurfewNotConfigured() {
        assertFalse(NightCurfewValidator.isWithinCurfew(
                Instant.parse("2026-12-22T02:00:00Z"),
                "Europe/Lisbon",
                null,
                null
        ));
    }

    @Test
    void detectsCurfewCrossingMidnightInWinter() {
        LocalTime start = LocalTime.of(23, 0);
        LocalTime end = LocalTime.of(6, 0);

        // Intervalo semi-aberto [23:00, 06:00)
        assertFalse(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T22:59:00Z"), "Europe/Lisbon", start, end));
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T23:00:00Z"), "Europe/Lisbon", start, end));
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T02:15:00Z"), "Europe/Lisbon", start, end));
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T05:59:00Z"), "Europe/Lisbon", start, end));
        assertFalse(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T06:00:00Z"), "Europe/Lisbon", start, end));
    }

    @Test
    void convertsUtcToSummerTimeForLisbon() {
        LocalTime start = LocalTime.of(23, 0);
        LocalTime end = LocalTime.of(6, 0);

        // Julho em Europe/Lisbon = UTC+1 (WEST)
        // 22:30Z -> 23:30 local (dentro do curfew)
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-07-15T22:30:00Z"), "Europe/Lisbon", start, end));
        // 05:30Z -> 06:30 local (fora do curfew)
        assertFalse(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-07-15T05:30:00Z"), "Europe/Lisbon", start, end));
    }

    @Test
    void detectsSameDayCurfewWindow() {
        LocalTime start = LocalTime.of(1, 0);
        LocalTime end = LocalTime.of(5, 0);

        assertFalse(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T00:59:00Z"), "UTC", start, end));
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T01:00:00Z"), "UTC", start, end));
        assertTrue(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T04:59:00Z"), "UTC", start, end));
        assertFalse(NightCurfewValidator.isWithinCurfew(Instant.parse("2026-12-22T05:00:00Z"), "UTC", start, end));
    }

    @Test
    void throwsWhenTimezoneMissingOrTimesEqual() {
        assertThrows(IllegalStateException.class, () -> NightCurfewValidator.isWithinCurfew(
                Instant.parse("2026-12-22T02:00:00Z"), "", LocalTime.of(23, 0), LocalTime.of(6, 0)));

        assertThrows(IllegalStateException.class, () -> NightCurfewValidator.isWithinCurfew(
                Instant.parse("2026-12-22T02:00:00Z"), "Europe/Lisbon", LocalTime.of(2, 0), LocalTime.of(2, 0)));
    }
}

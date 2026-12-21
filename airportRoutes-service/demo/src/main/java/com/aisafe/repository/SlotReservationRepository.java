package com.aisafe.repository;

import com.aisafe.model.SlotReservation;
import com.aisafe.model.SlotReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface SlotReservationRepository extends JpaRepository<SlotReservation, Long> {

    Optional<SlotReservation> findBySagaId(String sagaId);

    long countByAirportIataAndSlotHourUtcAndStatus(
            String airportIata,
            Instant slotHourUtc,
            SlotReservationStatus status
    );
}

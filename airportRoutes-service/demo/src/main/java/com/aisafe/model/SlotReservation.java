package com.aisafe.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "slot_reservations",
        indexes = {
                @Index(name = "idx_slot_airport_hour_status", columnList = "airport_iata, slot_hour_utc, status")
        }
)
public class SlotReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "saga_id", nullable = false, unique = true, length = 100)
    private String sagaId;

    @Column(name = "flight_reference", nullable = false, length = 100)
    private String flightReference;

    @Column(name = "airport_iata", nullable = false, length = 3)
    private String airportIata;

    @Column(name = "route_id", nullable = false)
    private Long routeId;

    @Column(name = "slot_hour_utc", nullable = false)
    private Instant slotHourUtc;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SlotReservationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    protected SlotReservation() {
    }

    public SlotReservation(String sagaId,
                           String flightReference,
                           String airportIata,
                           Long routeId,
                           Instant slotHourUtc) {
        this.sagaId = sagaId;
        this.flightReference = flightReference;
        this.airportIata = airportIata;
        this.routeId = routeId;
        this.slotHourUtc = slotHourUtc;
        this.status = SlotReservationStatus.RESERVED;
        this.createdAt = Instant.now();
    }

    public void release() {
        if (this.status == SlotReservationStatus.RELEASED) {
            return;
        }
        this.status = SlotReservationStatus.RELEASED;
        this.releasedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getSagaId() { return sagaId; }
    public String getFlightReference() { return flightReference; }
    public String getAirportIata() { return airportIata; }
    public Long getRouteId() { return routeId; }
    public Instant getSlotHourUtc() { return slotHourUtc; }
    public SlotReservationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReleasedAt() { return releasedAt; }
}

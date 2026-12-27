package com.aisafe.saga;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "sfo_saga_states")
public class SfoSagaState {

    @Id
    private String sagaId;
    private String flightNumber;
    private String originIata;
    private String destinationIata;
    private String aircraftRegistration;
    private Instant scheduledDeparture;
    private Instant scheduledArrival;
    private String step;       // T2_PENDING, T3_PENDING, COMPLETED, COMPENSATING_T2, COMPENSATED, FAILED
    private String reason;
    private String initiatedBy;
    private Instant startedAt;
    private Instant updatedAt;

    protected SfoSagaState() {}

    public SfoSagaState(String sagaId, String flightNumber, String originIata, String destinationIata,
                        String aircraftRegistration, Instant scheduledDeparture, Instant scheduledArrival,
                        String step, String initiatedBy, Instant startedAt) {
        this.sagaId = sagaId;
        this.flightNumber = flightNumber;
        this.originIata = originIata;
        this.destinationIata = destinationIata;
        this.aircraftRegistration = aircraftRegistration;
        this.scheduledDeparture = scheduledDeparture;
        this.scheduledArrival = scheduledArrival;
        this.step = step;
        this.initiatedBy = initiatedBy;
        this.startedAt = startedAt;
        this.updatedAt = startedAt;
    }

    public String getSagaId() { return sagaId; }
    public String getFlightNumber() { return flightNumber; }
    public String getOriginIata() { return originIata; }
    public String getDestinationIata() { return destinationIata; }
    public String getAircraftRegistration() { return aircraftRegistration; }
    public Instant getScheduledDeparture() { return scheduledDeparture; }
    public Instant getScheduledArrival() { return scheduledArrival; }
    public String getStep() { return step; }
    public String getReason() { return reason; }
    public String getInitiatedBy() { return initiatedBy; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void transitionTo(String newStep, String reason) {
        this.step = newStep;
        this.reason = reason;
        this.updatedAt = Instant.now();
    }
}
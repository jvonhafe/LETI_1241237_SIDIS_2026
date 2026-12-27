package com.aisafe.eventsourcing;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "aircraft_events",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_aircraft_event_version",
                columnNames = {"aggregate_id", "version"}
        ),
        indexes = {
                @Index(name = "idx_aircraft_events_agg_ver", columnList = "aggregate_id, version"),
                @Index(name = "idx_aircraft_events_agg_time", columnList = "aggregate_id, occurred_at")
        }
)
@Getter
@NoArgsConstructor
public class AircraftStoredEvent {

    @Id
    private String eventId;

    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "schema_version", nullable = false)
    private int schemaVersion;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "principal", nullable = false)
    private String principal;

    @Column(name = "saga_id")
    private String sagaId;

    public AircraftStoredEvent(String aggregateId, long version, String eventType, int schemaVersion,
                               String payload, Instant occurredAt, String principal, String sagaId) {
        this.eventId = UUID.randomUUID().toString();
        this.aggregateId = aggregateId;
        this.version = version;
        this.eventType = eventType;
        this.schemaVersion = schemaVersion;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.principal = principal;
        this.sagaId = sagaId;
    }
}
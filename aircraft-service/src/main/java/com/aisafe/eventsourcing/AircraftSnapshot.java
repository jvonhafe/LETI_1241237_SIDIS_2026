package com.aisafe.eventsourcing;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(
        name = "aircraft_snapshots",
        indexes = @Index(name = "idx_aircraft_snap_agg_ver", columnList = "aggregate_id, version")
)
@Getter
@NoArgsConstructor
public class AircraftSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "state_json", nullable = false, columnDefinition = "TEXT")
    private String stateJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public AircraftSnapshot(String aggregateId, long version, String stateJson, Instant createdAt) {
        this.aggregateId = aggregateId;
        this.version = version;
        this.stateJson = stateJson;
        this.createdAt = createdAt;
    }
}
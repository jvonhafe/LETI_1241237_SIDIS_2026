package com.aisafe.eventsourcing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AircraftSnapshotRepository extends JpaRepository<AircraftSnapshot, Long> {

    Optional<AircraftSnapshot> findTopByAggregateIdOrderByVersionDesc(String aggregateId);
}
package com.aisafe.eventsourcing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface AircraftEventStoreRepository extends JpaRepository<AircraftStoredEvent, String> {

    List<AircraftStoredEvent> findByAggregateIdOrderByVersionAsc(String aggregateId);

    List<AircraftStoredEvent> findByAggregateIdAndVersionGreaterThanOrderByVersionAsc(String aggregateId, long version);

    List<AircraftStoredEvent> findByAggregateIdAndOccurredAtLessThanEqualOrderByVersionAsc(String aggregateId, Instant at);

    boolean existsByAggregateId(String aggregateId);

    @Query("SELECT DISTINCT e.aggregateId FROM AircraftStoredEvent e")
    List<String> findAllAggregateIds();
}
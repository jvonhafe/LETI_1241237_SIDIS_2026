package com.aisafe.controller;

import com.aisafe.eventsourcing.AircraftAggregate;
import com.aisafe.eventsourcing.AircraftEventStoreService;
import com.aisafe.eventsourcing.AircraftStoredEvent;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v3/aircraft")
public class AircraftV3Controller {

    private final AircraftEventStoreService eventStoreService;

    public AircraftV3Controller(AircraftEventStoreService eventStoreService) {
        this.eventStoreService = eventStoreService;
    }

    @Operation(summary = "Query temporal: estado da aeronave num instante no passado (Event Sourcing)")
    @GetMapping("/{id}/state")
    @PreAuthorize("hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'MAINTENANCE_ENGINEER', 'AUDITOR', 'ATCC')")
    public ResponseEntity<AircraftAggregate> getStateAt(
            @PathVariable String id,
            @RequestParam("at") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant at) {
        return ResponseEntity.ok(eventStoreService.loadAggregateAt(id.toUpperCase(), at));
    }

    @Operation(summary = "Histórico imutável de eventos da aeronave (Audit Trail)")
    @GetMapping("/{id}/events")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR', 'MAINTENANCE_ENGINEER', 'FLIGHT_PLANNER', 'ATCC')")
    public ResponseEntity<List<AircraftStoredEvent>> getEventHistory(@PathVariable String id) {
        return ResponseEntity.ok(eventStoreService.getEventHistory(id.toUpperCase()));
    }

    public record RebuildResponse(int rebuiltAircraft) {}

    @Operation(summary = "Reconstruir projeções CQRS de raiz por replay de todos os eventos")
    @PostMapping("/projections/rebuild")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<RebuildResponse> rebuildProjections() {
        int count = eventStoreService.rebuildAllProjections();
        return ResponseEntity.ok(new RebuildResponse(count));
    }
}
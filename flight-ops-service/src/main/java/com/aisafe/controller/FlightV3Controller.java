package com.aisafe.controller;

import com.aisafe.application.dto.FlightResponseV3DTO;
import com.aisafe.application.dto.FlightStatusV3DTO;
import com.aisafe.application.dto.ScheduleFlightRequestDTO;
import com.aisafe.saga.SfoSagaOrchestrator;
import com.aisafe.saga.SfoSagaState;
import com.aisafe.saga.SfoSagaStateRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v3/flights")
public class FlightV3Controller {

    private final SfoSagaOrchestrator orchestrator;
    private final SfoSagaStateRepository sagaRepo;

    public FlightV3Controller(SfoSagaOrchestrator orchestrator,
                              SfoSagaStateRepository sagaRepo) {
        this.orchestrator = orchestrator;
        this.sagaRepo = sagaRepo;
    }

    /** Inicia a Saga SFO (T1 local -> T2 -> T3 -> T4) */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'SERVICE')")
    public ResponseEntity<FlightResponseV3DTO> scheduleFlight(
            @RequestBody ScheduleFlightRequestDTO req,
            Authentication auth) {
        String principal = (auth != null) ? auth.getName() : "anonymous";
        SfoSagaState state = orchestrator.startSaga(
                req.flightNumber(),
                req.originIata(),
                req.destinationIata(),
                req.aircraftRegistration(),
                req.scheduledDeparture(),
                req.scheduledArrival(),
                req.aircraftCategory(),
                principal
        );
        return ResponseEntity.accepted().body(toV3Response(state));
    }

    /** Lista todas as execucoes da Saga SFO no formato v3 (A3) */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'SERVICE', 'AUDITOR')")
    public ResponseEntity<List<FlightResponseV3DTO>> listAll() {
        List<FlightResponseV3DTO> result = sagaRepo.findAll().stream()
                .map(this::toV3Response)
                .toList();
        return ResponseEntity.ok(result);
    }

    /** Consulta o estado de uma Saga SFO pelo sagaId */
    @GetMapping("/{sagaId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'SERVICE', 'AUDITOR')")
    public ResponseEntity<FlightResponseV3DTO> getBySagaId(@PathVariable String sagaId) {
        return sagaRepo.findById(sagaId)
                .map(state -> ResponseEntity.ok(toV3Response(state)))
                .orElse(ResponseEntity.notFound().build());
    }

    private FlightResponseV3DTO toV3Response(SfoSagaState s) {
        String renamedCode = switch (s.getStep()) {
            case "T2_PENDING" -> "OPS_PENDING_ROUTE_SLOT";
            case "T3_PENDING" -> "OPS_PENDING_AIRCRAFT";
            case "COMPLETED" -> "OPS_SCHEDULED";
            case "COMPENSATING_T2" -> "OPS_COMPENSATING";
            case "COMPENSATED" -> "OPS_CANCELLED";
            case "FAILED" -> "OPS_REJECTED";
            default -> "OPS_" + s.getStep();
        };
        return new FlightResponseV3DTO(
                s.getSagaId(),
                s.getFlightNumber(),
                s.getOriginIata(),
                s.getDestinationIata(),
                s.getAircraftRegistration(),
                s.getScheduledDeparture(),
                s.getScheduledArrival(),
                new FlightStatusV3DTO(renamedCode, s.getReason(), s.getUpdatedAt())
        );
    }
}
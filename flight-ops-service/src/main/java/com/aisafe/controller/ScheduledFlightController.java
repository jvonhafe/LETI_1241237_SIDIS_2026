package com.aisafe.controller;

import com.aisafe.application.usecase.*;
import com.aisafe.cqrs.query.FlightReadModel;
import com.aisafe.model.ScheduledFlight;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/flights")
@PreAuthorize("hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'SERVICE')")
public class ScheduledFlightController {

    private static final String SUNSET_DATE = "Wed, 30 Jun 2027 23:59:59 GMT";
    private static final String SUCCESSOR_LINK = "</api/v3/flights>; rel=\"successor-version\"";

    private final CreateFlightUseCase createFlightUseCase;
    private final GetAllFlightsUseCase getAllFlightsUseCase;
    private final GetFlightByNumberUseCase getFlightByNumberUseCase;
    private final UpdateFlightUseCase updateFlightUseCase;
    private final DeleteFlightUseCase deleteFlightUseCase;
    private final GetFlightWithDetailsUseCase getFlightWithDetailsUseCase;

    public ScheduledFlightController(CreateFlightUseCase createFlightUseCase,
                                     GetAllFlightsUseCase getAllFlightsUseCase,
                                     GetFlightByNumberUseCase getFlightByNumberUseCase,
                                     UpdateFlightUseCase updateFlightUseCase,
                                     DeleteFlightUseCase deleteFlightUseCase,
                                     GetFlightWithDetailsUseCase getFlightWithDetailsUseCase) {
        this.createFlightUseCase = createFlightUseCase;
        this.getAllFlightsUseCase = getAllFlightsUseCase;
        this.getFlightByNumberUseCase = getFlightByNumberUseCase;
        this.updateFlightUseCase = updateFlightUseCase;
        this.deleteFlightUseCase = deleteFlightUseCase;
        this.getFlightWithDetailsUseCase = getFlightWithDetailsUseCase;
    }

    @PostMapping
    public ResponseEntity<ScheduledFlight> createFlight(@RequestBody ScheduledFlight flight) {
        return ResponseEntity.ok()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .body(createFlightUseCase.execute(flight));
    }

    @GetMapping
    public ResponseEntity<List<FlightReadModel>> getAllFlights() {
        return ResponseEntity.ok()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .body(getAllFlightsUseCase.execute());
    }

    @GetMapping("/{flightNumber}")
    public ResponseEntity<FlightReadModel> getFlightByNumber(@PathVariable String flightNumber) {
        return ResponseEntity.ok()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .body(getFlightByNumberUseCase.execute(flightNumber));
    }

    @PutMapping("/{flightNumber}")
    public ResponseEntity<ScheduledFlight> updateFlight(@PathVariable String flightNumber,
                                                        @RequestBody ScheduledFlight updatedFlight) {
        return ResponseEntity.ok()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .body(updateFlightUseCase.execute(flightNumber, updatedFlight));
    }

    @DeleteMapping("/{flightNumber}")
    public ResponseEntity<Void> deleteFlight(@PathVariable String flightNumber) {
        deleteFlightUseCase.execute(flightNumber);
        return ResponseEntity.noContent()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .build();
    }

    @GetMapping("/{flightNumber}/details")
    public ResponseEntity<?> getFlightWithAircraftDetails(
            @PathVariable String flightNumber,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        Map<String, Object> result = getFlightWithDetailsUseCase.execute(flightNumber, authHeader);
        String dataStatus = String.valueOf(result.getOrDefault("routeDataStatus", "fresh"));
        return ResponseEntity.ok()
                .header("Deprecation", "true")
                .header("Sunset", SUNSET_DATE)
                .header("Link", SUCCESSOR_LINK)
                .header("X-Data-Status", dataStatus)
                .body(result);
    }
}
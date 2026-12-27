package com.aisafe.application.usecase;

import com.aisafe.cqrs.query.FlightReadModel;
import com.aisafe.cqrs.query.FlightReadModelRepository;
import com.aisafe.grpc.AirportRoutesGrpcClient;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class GetFlightWithDetailsUseCase {

    private final FlightReadModelRepository flightReadRepository;
    private final AirportRoutesGrpcClient airportRoutesGrpcClient;

    public GetFlightWithDetailsUseCase(FlightReadModelRepository flightReadRepository,
                                       AirportRoutesGrpcClient airportRoutesGrpcClient) {
        this.flightReadRepository = flightReadRepository;
        this.airportRoutesGrpcClient = airportRoutesGrpcClient;
    }

    public Map<String, Object> execute(String flightNumber, String authHeader) {
        FlightReadModel flight = flightReadRepository.findById(flightNumber)
                .orElseThrow(() -> new RuntimeException("Voo não encontrado: " + flightNumber));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("flight", flight);
        response.put("aircraftId", flight.getAircraftId());

        try {
            var originResult = airportRoutesGrpcClient
                    .checkAirportOperationalAsync(flight.getOriginAirportId(), authHeader)
                    .join();
            response.put("originAirportStatus", Map.of(
                    "iataCode", originResult.data().getIataCode(),
                    "status", originResult.data().getStatus(),
                    "curfewStartLocal", originResult.data().getCurfewStartLocal(),
                    "curfewEndLocal", originResult.data().getCurfewEndLocal(),
                    "stale", originResult.stale()
            ));
            response.put("routeDataStatus", originResult.stale() ? "stale" : "fresh");
        } catch (Exception e) {
            response.put("originAirportStatus", "Indisponível (sem cache local): " + e.getMessage());
            response.put("routeDataStatus", "unavailable");
        }

        return response;
    }
}
package com.aisafe.grpc;

import com.aisafe.config.AccessRules;
import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.util.Optional;

/**
 * Implementação de src/main/proto/airport_routes.proto. A autenticação é feita pelo GrpcSecurityInterceptor.
 * O proto3 não tem null: um valor em falta na BD segue como "" ou 0.
 */
@Service
public class AirportRoutesGrpcEndpoint extends AirportRoutesGrpcServiceGrpc.AirportRoutesGrpcServiceImplBase {

    private final RouteRepository routeRepository;
    private final AirportRepository airportRepository;

    public AirportRoutesGrpcEndpoint(RouteRepository routeRepository, AirportRepository airportRepository) {
        this.routeRepository = routeRepository;
        this.airportRepository = airportRepository;
    }

    @Override
    @PreAuthorize(AccessRules.READ_ROUTES)
    public void getRouteDetails(RouteRequest request, StreamObserver<RouteDetailsResponse> response) {
        if (request.getRouteId() <= 0) {
            fail(response, Status.INVALID_ARGUMENT, "route_id must be greater than zero");
            return;
        }
        Optional<Route> route = routeRepository.findById(request.getRouteId());
        if (route.isEmpty()) {
            fail(response, Status.NOT_FOUND, "Route not found: " + request.getRouteId());
            return;
        }
        reply(response, toResponse(route.get()));
    }

    @Override
    @PreAuthorize(AccessRules.READ_AIRPORTS)
    public void checkAirportOperational(AirportRequest request, StreamObserver<AirportStatusResponse> response) {
        IataCode iataCode;
        try {
            iataCode = new IataCode(request.getIataCode());
        } catch (IllegalArgumentException e) {
            fail(response, Status.INVALID_ARGUMENT, "iata_code must have exactly 3 letters");
            return;
        }
        Optional<Airport> airport = airportRepository.findById(iataCode);
        if (airport.isEmpty()) {
            fail(response, Status.NOT_FOUND, "Airport not found: " + iataCode.getCode());
            return;
        }
        reply(response, toResponse(airport.get()));
    }

    private static RouteDetailsResponse toResponse(Route route) {
        Airport origin = route.getOriginAirport();
        Airport destination = route.getDestinationAirport();
        return RouteDetailsResponse.newBuilder()
                .setRouteId(route.getId())
                .setOriginIata(origin.getIataCode().getCode())
                .setDestinationIata(destination.getIataCode().getCode())
                .setStatus(route.getStatus() == null ? "" : route.getStatus().name())
                .setDistanceKm(route.getDistanceKm() == null ? 0 : route.getDistanceKm())
                .setEstimatedFlightTimeMinutes(
                        route.getEstimatedFlightTimeMinutes() == null ? 0 : route.getEstimatedFlightTimeMinutes())
                .setOriginCertificationCategory(origin.getCertificationCategory())
                .setDestinationCertificationCategory(destination.getCertificationCategory())
                .build();
    }

    private static AirportStatusResponse toResponse(Airport airport) {
        return AirportStatusResponse.newBuilder()
                .setIataCode(airport.getIataCode().getCode())
                .setStatus(text(airport.getStatus()))
                .setTimezone(text(airport.getTimezone()))
                .setCertificationCategory(airport.getCertificationCategory())
                .setHourlySlotCapacity(airport.getHourlySlotCapacity())
                .setCurfewStartLocal(text(airport.getCurfewStartLocal()))
                .setCurfewEndLocal(text(airport.getCurfewEndLocal()))
                .build();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    /** ISO-8601, ex.: "23:00". */
    private static String text(LocalTime value) {
        return value == null ? "" : value.toString();
    }

    private static <T> void reply(StreamObserver<T> response, T message) {
        response.onNext(message);
        response.onCompleted();
    }

    private static void fail(StreamObserver<?> response, Status status, String description) {
        response.onError(status.withDescription(description).asRuntimeException());
    }
}

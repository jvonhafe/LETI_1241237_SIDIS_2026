package com.aisafe.application.usecase;

import com.aisafe.messaging.saga.ReleaseSlotCommand;
import com.aisafe.messaging.saga.ReserveRouteAndSlotCommand;
import com.aisafe.messaging.saga.RouteAndSlotReply;
import com.aisafe.model.*;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.ProcessedMessageRepository;
import com.aisafe.repository.RouteRepository;
import com.aisafe.repository.SlotReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class SfoT2UseCase {

    private final RouteRepository routeRepository;
    private final AirportRepository airportRepository;
    private final SlotReservationRepository slotReservationRepository;
    private final ProcessedMessageRepository processedMessageRepository;

    public SfoT2UseCase(RouteRepository routeRepository,
                        AirportRepository airportRepository,
                        SlotReservationRepository slotReservationRepository,
                        ProcessedMessageRepository processedMessageRepository) {
        this.routeRepository = routeRepository;
        this.airportRepository = airportRepository;
        this.slotReservationRepository = slotReservationRepository;
        this.processedMessageRepository = processedMessageRepository;
    }

    @Transactional
    public Optional<RouteAndSlotReply> reserveRouteAndSlot(ReserveRouteAndSlotCommand cmd) {
        if (processedMessageRepository.existsById(cmd.messageId())) {
            return Optional.empty(); // Mensagem duplicada: ignora sem alterar estado
        }

        // Proteção extra se o orquestrador reenviar a mesma Saga com outro messageId
        Optional<SlotReservation> existing = slotReservationRepository.findBySagaId(cmd.sagaId());
        if (existing.isPresent()) {
            SlotReservation res = existing.get();
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            if (res.getStatus() == SlotReservationStatus.RESERVED) {
                return Optional.of(new RouteAndSlotReply(
                        UUID.randomUUID().toString(),
                        cmd.sagaId(),
                        cmd.messageId(),
                        "T2_RESERVE",
                        "APPROVED",
                        null,
                        "Slot already reserved for this Saga.",
                        res.getAirportIata(),
                        null,
                        res.getSlotHourUtc(),
                        res.getId(),
                        Instant.now()
                ));
            }
            return Optional.of(rejected(cmd, "SAGA_ALREADY_COMPENSATED",
                    "Slot reservation for this Saga was already released.",
                    res.getAirportIata(), null, res.getSlotHourUtc()));
        }

        Instant slotHourUtc = cmd.departureTimeUtc().truncatedTo(ChronoUnit.HOURS);

        Optional<Route> routeOpt = findRoute(cmd);
        if (routeOpt.isEmpty()) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "ROUTE_NOT_FOUND",
                    "Route " + describeRoute(cmd) + " not found.", null, null, slotHourUtc));
        }

        Route route = routeOpt.get();
        String originCode = route.getOriginAirport().getIataCode().getCode();
        String destinationCode = route.getDestinationAirport().getIataCode().getCode();

        if (route.getStatus() != RouteStatus.ACTIVE) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "ROUTE_INACTIVE",
                    "Route " + describeRoute(cmd) + " is not ACTIVE.", originCode, destinationCode, slotHourUtc));
        }

        // Lock pessimista no aeroporto de partida para evitar overbooking em concorrência
        Airport origin = airportRepository.findByIataCodeForUpdate(route.getOriginAirport().getIataCode())
                .orElseThrow(() -> new IllegalStateException("Origin airport not found: " + originCode));
        Airport destination = route.getDestinationAirport();

        if (!"OPERATIONAL".equals(origin.getStatus()) || !"OPERATIONAL".equals(destination.getStatus())) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "AIRPORT_NOT_OPERATIONAL",
                    "Origin or destination airport is not OPERATIONAL.", originCode, destinationCode, slotHourUtc));
        }

        if (!origin.isCertifiedFor(cmd.aircraftCategory()) || !destination.isCertifiedFor(cmd.aircraftCategory())) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "AIRPORT_NOT_CERTIFIED",
                    "Airports are not certified for aircraft category " + cmd.aircraftCategory() + ".",
                    originCode, destinationCode, slotHourUtc));
        }

        // Regra de negócio do Grupo 3 (R0): Night Curfew no aeroporto de partida
        if (NightCurfewValidator.isWithinCurfew(
                cmd.departureTimeUtc(),
                origin.getTimezone(),
                origin.getCurfewStartLocal(),
                origin.getCurfewEndLocal())) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "NIGHT_CURFEW_VIOLATION",
                    "Departure time falls within the night curfew of " + originCode + ".",
                    originCode, destinationCode, slotHourUtc));
        }

        long reservedCount = slotReservationRepository.countByAirportIataAndSlotHourUtcAndStatus(
                originCode, slotHourUtc, SlotReservationStatus.RESERVED);
        if (reservedCount >= origin.getHourlySlotCapacity()) {
            markProcessed(cmd.messageId(), "SFO_T2_RESERVE");
            return Optional.of(rejected(cmd, "SLOT_UNAVAILABLE",
                    "No departure slots available at " + originCode + " for hour " + slotHourUtc + ".",
                    originCode, destinationCode, slotHourUtc));
        }

        SlotReservation reservation = slotReservationRepository.save(
                new SlotReservation(cmd.sagaId(), flightReference(cmd), originCode, route.getId(), slotHourUtc)
        );
        markProcessed(cmd.messageId(), "SFO_T2_RESERVE");

        return Optional.of(new RouteAndSlotReply(
                UUID.randomUUID().toString(),
                cmd.sagaId(),
                cmd.messageId(),
                "T2_RESERVE",
                "APPROVED",
                null,
                "Route validated and departure slot reserved.",
                originCode,
                destinationCode,
                slotHourUtc,
                reservation.getId(),
                Instant.now()
        ));
    }

    @Transactional
    public Optional<RouteAndSlotReply> releaseSlot(ReleaseSlotCommand cmd) {
        if (processedMessageRepository.existsById(cmd.messageId())) {
            return Optional.empty(); // Compensação duplicada: ignora
        }

        Optional<SlotReservation> reservationOpt = slotReservationRepository.findBySagaId(cmd.sagaId());
        String originCode = null;
        Instant slotHourUtc = null;
        Long reservationId = null;
        String message = "No reservation found to release (noop compensation).";

        if (reservationOpt.isPresent()) {
            SlotReservation reservation = reservationOpt.get();
            reservation.release();
            slotReservationRepository.save(reservation);
            originCode = reservation.getAirportIata();
            slotHourUtc = reservation.getSlotHourUtc();
            reservationId = reservation.getId();
            message = "Departure slot released.";
        }

        markProcessed(cmd.messageId(), "SFO_T2_RELEASE");

        return Optional.of(new RouteAndSlotReply(
                UUID.randomUUID().toString(),
                cmd.sagaId(),
                cmd.messageId(),
                "T2_RELEASE",
                "RELEASED",
                null,
                message,
                originCode,
                null,
                slotHourUtc,
                reservationId,
                Instant.now()
        ));
    }

    private Optional<Route> findRoute(ReserveRouteAndSlotCommand cmd) {
        if (cmd.routeId() != null) {
            return routeRepository.findById(cmd.routeId());
        }
        // Pode haver rotas antigas desativadas entre os mesmos aeroportos: a ativa tem prioridade
        List<Route> candidates = routeRepository.findByIataCodes(normalize(cmd.originIata()), normalize(cmd.destinationIata()));
        return candidates.stream()
                .filter(route -> route.getStatus() == RouteStatus.ACTIVE)
                .findFirst()
                .or(() -> candidates.stream().findFirst());
    }

    private String describeRoute(ReserveRouteAndSlotCommand cmd) {
        return cmd.routeId() != null
                ? String.valueOf(cmd.routeId())
                : normalize(cmd.originIata()) + "-" + normalize(cmd.destinationIata());
    }

    /** A coluna é obrigatória e o flight-ops-service não envia a referência do voo: nesse caso fica o sagaId. */
    private String flightReference(ReserveRouteAndSlotCommand cmd) {
        return cmd.flightReference() == null || cmd.flightReference().isBlank() ? cmd.sagaId() : cmd.flightReference();
    }

    private static String normalize(String iata) {
        return iata.trim().toUpperCase(Locale.ROOT);
    }

    private void markProcessed(String messageId, String consumerName) {
        processedMessageRepository.saveAndFlush(new ProcessedMessage(messageId, consumerName, Instant.now()));
    }

    private RouteAndSlotReply rejected(ReserveRouteAndSlotCommand cmd,
                                       String reasonCode,
                                       String reasonMessage,
                                       String originIata,
                                       String destinationIata,
                                       Instant slotHourUtc) {
        return new RouteAndSlotReply(
                UUID.randomUUID().toString(),
                cmd.sagaId(),
                cmd.messageId(),
                "T2_RESERVE",
                "REJECTED",
                reasonCode,
                reasonMessage,
                originIata,
                destinationIata,
                slotHourUtc,
                null,
                Instant.now()
        );
    }
}

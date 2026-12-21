package com.aisafe.application.usecase;

import com.aisafe.messaging.saga.ReleaseSlotCommand;
import com.aisafe.messaging.saga.ReserveRouteAndSlotCommand;
import com.aisafe.messaging.saga.RouteAndSlotReply;
import com.aisafe.model.*;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.ProcessedMessageRepository;
import com.aisafe.repository.RouteRepository;
import com.aisafe.repository.SlotReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SfoT2UseCaseTest {

    @Mock
    private RouteRepository routeRepository;
    @Mock
    private AirportRepository airportRepository;
    @Mock
    private SlotReservationRepository slotReservationRepository;
    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    private SfoT2UseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new SfoT2UseCase(
                routeRepository,
                airportRepository,
                slotReservationRepository,
                processedMessageRepository
        );
    }

    @Test
    void reserveRouteAndSlot_approvesWhenValidAndSlotAvailable() {
        Airport origin = buildAirport("OPO", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 2, LocalTime.of(23, 0), LocalTime.of(6, 0));
        Airport dest = buildAirport("LIS", "Europe/Lisbon", "OPERATIONAL", "CAT_II", 5, null, null);
        Route route = buildRoute(1L, origin, dest, RouteStatus.ACTIVE);

        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-1", "saga-1", "TP101", 1L, "CAT_II", Instant.parse("2026-12-22T10:30:00Z")
        );

        when(processedMessageRepository.existsById("msg-1")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-1")).thenReturn(Optional.empty());
        when(routeRepository.findById(1L)).thenReturn(Optional.of(route));
        when(airportRepository.findByIataCodeForUpdate(origin.getIataCode())).thenReturn(Optional.of(origin));
        when(slotReservationRepository.countByAirportIataAndSlotHourUtcAndStatus(
                "OPO", Instant.parse("2026-12-22T10:00:00Z"), SlotReservationStatus.RESERVED)).thenReturn(1L);
        when(slotReservationRepository.save(any(SlotReservation.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        RouteAndSlotReply reply = replyOpt.get();
        assertEquals("T2_RESERVE", reply.step());
        assertEquals("APPROVED", reply.status());
        assertNull(reply.reasonCode());
        assertEquals("OPO", reply.originIata());
        assertEquals("LIS", reply.destinationIata());
        assertEquals(Instant.parse("2026-12-22T10:00:00Z"), reply.slotHourUtc());
        verify(slotReservationRepository).save(any(SlotReservation.class));
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void reserveRouteAndSlot_rejectsNightCurfewViolation_R0() {
        Airport origin = buildAirport("OPO", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 5, LocalTime.of(23, 0), LocalTime.of(6, 0));
        Airport dest = buildAirport("LIS", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 5, null, null);
        Route route = buildRoute(1L, origin, dest, RouteStatus.ACTIVE);

        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-r0", "saga-r0", "TP999", 1L, "CAT_II", Instant.parse("2026-12-22T23:30:00Z")
        );

        when(processedMessageRepository.existsById("msg-r0")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-r0")).thenReturn(Optional.empty());
        when(routeRepository.findById(1L)).thenReturn(Optional.of(route));
        when(airportRepository.findByIataCodeForUpdate(origin.getIataCode())).thenReturn(Optional.of(origin));

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("REJECTED", replyOpt.get().status());
        assertEquals("NIGHT_CURFEW_VIOLATION", replyOpt.get().reasonCode());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void reserveRouteAndSlot_rejectsWhenSlotCapacityReached() {
        Airport origin = buildAirport("OPO", "Europe/Lisbon", "OPERATIONAL", "CAT_II", 2, null, null);
        Airport dest = buildAirport("LIS", "Europe/Lisbon", "OPERATIONAL", "CAT_II", 5, null, null);
        Route route = buildRoute(1L, origin, dest, RouteStatus.ACTIVE);

        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-slot", "saga-slot", "TP200", 1L, "CAT_II", Instant.parse("2026-12-22T12:45:00Z")
        );

        when(processedMessageRepository.existsById("msg-slot")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-slot")).thenReturn(Optional.empty());
        when(routeRepository.findById(1L)).thenReturn(Optional.of(route));
        when(airportRepository.findByIataCodeForUpdate(origin.getIataCode())).thenReturn(Optional.of(origin));
        when(slotReservationRepository.countByAirportIataAndSlotHourUtcAndStatus(
                "OPO", Instant.parse("2026-12-22T12:00:00Z"), SlotReservationStatus.RESERVED)).thenReturn(2L);

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("REJECTED", replyOpt.get().status());
        assertEquals("SLOT_UNAVAILABLE", replyOpt.get().reasonCode());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void reserveRouteAndSlot_rejectsWhenRouteInactive() {
        Airport origin = buildAirport("OPO", "Europe/Lisbon", "OPERATIONAL", "CAT_II", 5, null, null);
        Airport dest = buildAirport("LIS", "Europe/Lisbon", "OPERATIONAL", "CAT_II", 5, null, null);
        Route route = buildRoute(1L, origin, dest, RouteStatus.DEACTIVATED);

        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-inact", "saga-inact", "TP201", 1L, "CAT_II", Instant.parse("2026-12-22T12:00:00Z")
        );

        when(processedMessageRepository.existsById("msg-inact")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-inact")).thenReturn(Optional.empty());
        when(routeRepository.findById(1L)).thenReturn(Optional.of(route));

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("REJECTED", replyOpt.get().status());
        assertEquals("ROUTE_INACTIVE", replyOpt.get().reasonCode());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void reserveRouteAndSlot_rejectsWhenAirportNotCertified() {
        Airport origin = buildAirport("OPO", "Europe/Lisbon", "OPERATIONAL", "CAT_I", 5, null, null);
        Airport dest = buildAirport("LIS", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 5, null, null);
        Route route = buildRoute(1L, origin, dest, RouteStatus.ACTIVE);

        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-cert", "saga-cert", "TP202", 1L, "CAT_III", Instant.parse("2026-12-22T12:00:00Z")
        );

        when(processedMessageRepository.existsById("msg-cert")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-cert")).thenReturn(Optional.empty());
        when(routeRepository.findById(1L)).thenReturn(Optional.of(route));
        when(airportRepository.findByIataCodeForUpdate(origin.getIataCode())).thenReturn(Optional.of(origin));

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("REJECTED", replyOpt.get().status());
        assertEquals("AIRPORT_NOT_CERTIFIED", replyOpt.get().reasonCode());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void reserveRouteAndSlot_ignoresDuplicateMessageId() {
        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-dup", "saga-dup", "TP300", 1L, "CAT_II", Instant.parse("2026-12-22T12:00:00Z")
        );
        when(processedMessageRepository.existsById("msg-dup")).thenReturn(true);

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isEmpty());
        verifyNoInteractions(routeRepository, airportRepository);
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserveRouteAndSlot_returnsApprovedIfSagaAlreadyReserved() {
        SlotReservation existing = new SlotReservation(
                "saga-1", "TP101", "OPO", 1L, Instant.parse("2026-12-22T10:00:00Z")
        );
        ReserveRouteAndSlotCommand cmd = new ReserveRouteAndSlotCommand(
                "msg-2", "saga-1", "TP101", 1L, "CAT_II", Instant.parse("2026-12-22T10:00:00Z")
        );

        when(processedMessageRepository.existsById("msg-2")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-1")).thenReturn(Optional.of(existing));

        Optional<RouteAndSlotReply> replyOpt = useCase.reserveRouteAndSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("APPROVED", replyOpt.get().status());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void releaseSlot_releasesReservationAndMarksProcessed() {
        SlotReservation existing = new SlotReservation(
                "saga-1", "TP101", "OPO", 1L, Instant.parse("2026-12-22T10:00:00Z")
        );
        ReleaseSlotCommand cmd = new ReleaseSlotCommand("rel-1", "saga-1", "TP101", "T3_AIRCRAFT_UNAVAILABLE");

        when(processedMessageRepository.existsById("rel-1")).thenReturn(false);
        when(slotReservationRepository.findBySagaId("saga-1")).thenReturn(Optional.of(existing));

        Optional<RouteAndSlotReply> replyOpt = useCase.releaseSlot(cmd);

        assertTrue(replyOpt.isPresent());
        assertEquals("T2_RELEASE", replyOpt.get().step());
        assertEquals("RELEASED", replyOpt.get().status());
        assertEquals(SlotReservationStatus.RELEASED, existing.getStatus());
        verify(slotReservationRepository).save(existing);
        verify(processedMessageRepository).saveAndFlush(any(ProcessedMessage.class));
    }

    @Test
    void releaseSlot_ignoresDuplicateMessageId() {
        ReleaseSlotCommand cmd = new ReleaseSlotCommand("rel-dup", "saga-1", "TP101", "T3_FAIL");
        when(processedMessageRepository.existsById("rel-dup")).thenReturn(true);

        Optional<RouteAndSlotReply> replyOpt = useCase.releaseSlot(cmd);

        assertTrue(replyOpt.isEmpty());
        verify(slotReservationRepository, never()).save(any());
        verify(processedMessageRepository, never()).saveAndFlush(any());
    }

    private Airport buildAirport(String code, String timezone, String status, String category,
                                 int capacity, LocalTime curfewStart, LocalTime curfewEnd) {
        IataCode iata = mock(IataCode.class);
        lenient().when(iata.getCode()).thenReturn(code);
        Airport airport = new Airport(iata, "Airport " + code, "City", "PT", timezone, status);
        airport.updateOperationalConstraints(category, capacity, curfewStart, curfewEnd);
        return airport;
    }

    private Route buildRoute(Long id, Airport origin, Airport destination, RouteStatus status) {
        Route route = new Route();
        route.setId(id);
        route.setOriginAirport(origin);
        route.setDestinationAirport(destination);
        route.setStatus(status);
        return route;
    }
}

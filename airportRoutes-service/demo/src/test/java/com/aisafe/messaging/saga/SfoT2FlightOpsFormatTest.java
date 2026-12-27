package com.aisafe.messaging.saga;

import com.aisafe.application.usecase.SfoT2UseCase;
import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.model.RouteStatus;
import com.aisafe.model.SlotReservation;
import com.aisafe.model.SlotReservationStatus;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import com.aisafe.repository.SlotReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O JSON que o flight-ops-service envia e lê, o formato antigo e as mensagens que vão para a DLQ. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SfoT2FlightOpsFormatTest {

    private static final String DAY = "2026-12-29T14:30:00Z";
    private static final String NIGHT = "2026-12-29T02:30:00Z";

    @Autowired
    private SfoT2UseCase useCase;
    @Autowired
    private MessageConverter converter;
    @Autowired
    private AirportRepository airports;
    @Autowired
    private RouteRepository routes;
    @Autowired
    private SlotReservationRepository reservations;

    private final String sagaId = UUID.randomUUID().toString();
    private final String messageId = UUID.randomUUID().toString();
    private T2MessageHarness t2;
    private Route inactive;
    private Route active;

    @BeforeEach
    void setUp() {
        t2 = new T2MessageHarness(useCase, converter);
        Airport fnc = airport("FNC");
        fnc.updateOperationalConstraints("CAT_III", 10, LocalTime.of(23, 0), LocalTime.of(6, 0));
        fnc = airports.save(fnc);
        Airport pdl = airports.save(airport("PDL"));
        inactive = route(fnc, pdl, RouteStatus.DEACTIVATED);
        active = route(fnc, pdl, RouteStatus.ACTIVE);
        route(pdl, fnc, RouteStatus.DEACTIVATED);
    }

    @Test
    void reservaAprovada() {
        JsonNode reply = json(t2.reserve(flightOpsReserve("FNC", "PDL", DAY)));

        assertEquals(sagaId, reply.get("sagaId").asString());
        assertEquals(messageId, reply.get("commandMessageId").asString());
        assertEquals("T2_RESERVE", reply.get("commandType").asString());
        assertTrue(reply.get("approved").asBoolean());
        assertTrue(reply.get("reason").isNull());
        assertEquals("FNC", reply.get("originIata").asString());
        assertEquals("PDL", reply.get("destinationIata").asString());
        assertTrue(reply.get("occurredAt").asString().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"));

        // Os campos que já existiam continuam na resposta
        assertEquals("T2_RESERVE", reply.get("step").asString());
        assertEquals("APPROVED", reply.get("status").asString());
        assertTrue(reply.get("reasonCode").isNull());
        assertFalse(reply.get("reasonMessage").asString().isBlank());
        assertEquals("2026-12-29T14:00:00Z", reply.get("slotHourUtc").asString());

        SlotReservation reservation = reservations.findBySagaId(sagaId).orElseThrow();
        assertEquals(reservation.getId(), reply.get("reservationId").asLong());
        assertEquals(active.getId(), reservation.getRouteId(), "a rota ativa tem prioridade sobre a desativada, mais antiga");
        assertEquals(sagaId, reservation.getFlightReference(), "sem flightReference, fica o sagaId");
    }

    @Test
    void iataEmMinusculasEComEspacos() {
        assertTrue(json(t2.reserve(flightOpsReserve(" fnc", "pdl ", DAY))).get("approved").asBoolean());
    }

    @Test
    void reservaRejeitadaPorCurfew() {
        JsonNode reply = json(t2.reserve(flightOpsReserve("FNC", "PDL", NIGHT)));

        assertEquals("T2_RESERVE", reply.get("commandType").asString());
        assertFalse(reply.get("approved").asBoolean());
        assertEquals("NIGHT_CURFEW_VIOLATION: Departure time falls within the night curfew of FNC.",
                reply.get("reason").asString());
        assertEquals("REJECTED", reply.get("status").asString());
        assertEquals("NIGHT_CURFEW_VIOLATION", reply.get("reasonCode").asString());
        assertTrue(reservations.findBySagaId(sagaId).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"FNC,OPX", "XXX,YYY", "F1,PDL", "FUNCHAL,PDL", "FNC,12"})
    void rotaInexistenteOuIataInvalidoResponde(String origin, String destination) {
        JsonNode reply = json(t2.reserve(flightOpsReserve(origin, destination, DAY)));

        assertFalse(reply.get("approved").asBoolean());
        assertEquals("ROUTE_NOT_FOUND", reply.get("reasonCode").asString());
        assertTrue(reply.get("reason").asString().startsWith("ROUTE_NOT_FOUND: "));
        assertTrue(reply.get("originIata").isNull());
        assertTrue(reservations.findBySagaId(sagaId).isEmpty());
    }

    @Test
    void soExisteRotaDesativada() {
        JsonNode reply = json(t2.reserve(flightOpsReserve("PDL", "FNC", DAY)));

        assertFalse(reply.get("approved").asBoolean());
        assertEquals("ROUTE_INACTIVE", reply.get("reasonCode").asString());
    }

    @Test
    void libertacao() {
        t2.reserve(flightOpsReserve("FNC", "PDL", DAY));

        JsonNode reply = json(t2.release(flightOpsRelease()));

        assertEquals("T2_RELEASE", reply.get("commandType").asString());
        assertTrue(reply.get("approved").asBoolean());
        assertTrue(reply.get("reason").isNull());
        assertEquals("FNC", reply.get("originIata").asString());
        assertTrue(reply.get("destinationIata").isNull());
        assertEquals("T2_RELEASE", reply.get("step").asString());
        assertEquals("RELEASED", reply.get("status").asString());
        assertTrue(reply.get("reservationId").isIntegralNumber());
        assertEquals("2026-12-29T14:00:00Z", reply.get("slotHourUtc").asString());
        assertEquals(SlotReservationStatus.RELEASED, reservations.findBySagaId(sagaId).orElseThrow().getStatus());
    }

    @Test
    void libertacaoSemReserva() {
        JsonNode reply = json(t2.release(flightOpsRelease()));

        assertTrue(reply.get("approved").asBoolean());
        assertEquals("RELEASED", reply.get("status").asString());
        assertTrue(reply.get("reservationId").isNull());
    }

    @Test
    void formatoAntigoContinuaAceite() {
        JsonNode reply = json(t2.reserve("""
                {"messageId":"%s","sagaId":"%s","flightReference":"TP1234","routeId":%d,"aircraftCategory":"CAT_II","departureTimeUtc":"%s"}"""
                .formatted(messageId, sagaId, active.getId(), DAY)));
        assertEquals("APPROVED", reply.get("status").asString());
        assertEquals("TP1234", reservations.findBySagaId(sagaId).orElseThrow().getFlightReference());

        JsonNode released = json(t2.release("""
                {"messageId":"%s","sagaId":"%s","flightReference":"TP1234","reason":"T3 falhou"}"""
                .formatted(UUID.randomUUID(), sagaId)));
        assertEquals("RELEASED", released.get("status").asString());
    }

    @Test
    void routeIdTemPrioridadeSobreOsIata() {
        JsonNode reply = json(t2.reserve("""
                {"messageId":"%s","sagaId":"%s","routeId":%d,"originIata":"FNC","destinationIata":"PDL","aircraftCategory":"CAT_II","scheduledDeparture":"%s"}"""
                .formatted(messageId, sagaId, inactive.getId(), DAY)));
        assertEquals("ROUTE_INACTIVE", reply.get("reasonCode").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{'sagaId':'s','messageId':'m','scheduledDeparture':'2026-12-29T14:30:00Z','aircraftCategory':'CAT_II'}",
            "{'sagaId':'s','messageId':'m','originIata':'FNC','scheduledDeparture':'2026-12-29T14:30:00Z','aircraftCategory':'CAT_II'}",
            "{'sagaId':'s','messageId':'m','originIata':'FNC','destinationIata':'PDL','aircraftCategory':'CAT_II'}",
            "{'sagaId':'s','messageId':'m','originIata':'FNC','destinationIata':'PDL','scheduledDeparture':'2026-12-29T14:30:00Z'}",
            "{'sagaId':'s','originIata':'FNC','destinationIata':'PDL','scheduledDeparture':'2026-12-29T14:30:00Z','aircraftCategory':'CAT_II'}",
            "{'messageId':'m','originIata':'FNC','destinationIata':'PDL','scheduledDeparture':'2026-12-29T14:30:00Z','aircraftCategory':'CAT_II'}"
    })
    void comandoIncompletoVaiParaADlq(String command) {
        assertThrows(AmqpRejectAndDontRequeueException.class, () -> t2.reserveExpectingDlq(command.replace('\'', '"')));
    }

    @ParameterizedTest
    @CsvSource({
            "2026-12-29T14:30:05Z, 2026-12-29T14:30:05.000Z",
            "2026-12-29T14:30:00Z, 2026-12-29T14:30:00.000Z",
            "2026-12-29T14:30:05.120Z, 2026-12-29T14:30:05.120Z",
            "2026-12-29T14:30:05.123456789Z, 2026-12-29T14:30:05.123Z"
    })
    void occurredAtTemSempreTresCasasDecimais(String occurredAt, String expected) {
        RouteAndSlotReply reply = new RouteAndSlotReply("m", "s", "c", "T2_RESERVE", "APPROVED", null, "ok",
                "FNC", "PDL", Instant.parse("2026-12-29T14:00:00Z"), 1L, Instant.parse(occurredAt));

        assertEquals(expected, json(converter.toMessage(reply, new MessageProperties())).get("occurredAt").asString());
    }

    /** Campos e ordem iguais aos do ReserveRouteAndSlotCommandDTO do flight-ops-service. */
    private String flightOpsReserve(String origin, String destination, String departure) {
        return """
                {"sagaId":"%s","messageId":"%s","originIata":"%s","destinationIata":"%s","scheduledDeparture":"%s","aircraftCategory":"CAT_II"}"""
                .formatted(sagaId, messageId, origin, destination, departure);
    }

    /** Campos e ordem iguais aos do ReleaseSlotCommandDTO do flight-ops-service. */
    private String flightOpsRelease() {
        return """
                {"sagaId":"%s","messageId":"%s","originIata":"FNC","scheduledDeparture":"%s"}"""
                .formatted(sagaId, UUID.randomUUID(), DAY);
    }

    private static JsonNode json(Message message) {
        return JsonMapper.shared().readTree(message.getBody());
    }

    private static Airport airport(String iata) {
        return new Airport(new IataCode(iata), iata, iata, "Portugal", "Atlantic/Madeira", "OPERATIONAL");
    }

    private Route route(Airport origin, Airport destination, RouteStatus status) {
        Route route = new Route();
        route.setOriginAirport(origin);
        route.setDestinationAirport(destination);
        route.setStatus(status);
        return routes.save(route);
    }
}

package com.aisafe.messaging.saga;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.aisafe.application.usecase.SfoT2UseCase;
import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Variante D1: verifica, do lado do provider, o contrato das respostas de T2 (fila sfo.t2.replies).
 *
 * O pact em src/test/resources/pacts é o gerado pelo T2ReplyPactConsumerTest do flight-ops-service, sem alterações.
 * As mensagens não são construídas à mão: o comando passa pelo consumer e pelo use case reais, e a resposta é
 * serializada pelo MessageConverter de produção.
 *
 * O contrato só verifica o tipo de approved, não o valor: os valores são verificados no SfoT2FlightOpsFormatTest.
 */
@Provider("airportRoutes-service")
@PactFolder("pacts")
@SpringBootTest
@ActiveProfiles("test")
class SfoT2ReplyPactProviderTest {

    @Autowired
    private SfoT2UseCase sfoT2UseCase;
    @Autowired
    private MessageConverter messageConverter;
    @Autowired
    private AirportRepository airports;
    @Autowired
    private RouteRepository routes;

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void verificaContrato(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @BeforeEach
    void setUp(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of(getClass().getPackageName())));
    }

    @State("Route and slot available for OPO to LIS")
    void rotaComSlots() {
        rotaOpoLis(null, null);
    }

    @State("Night curfew active for OPO departure")
    void rotaComCurfew() {
        rotaOpoLis(LocalTime.of(23, 0), LocalTime.of(6, 0));
    }

    @PactVerifyProvider("sfo.t2.reply approved event")
    MessageAndMetadata reservaAprovada() {
        return reserve("2026-12-29T14:30:00Z");
    }

    @PactVerifyProvider("sfo.t2.reply rejected event")
    MessageAndMetadata reservaRejeitadaPorCurfew() {
        return reserve("2026-12-29T02:30:00Z");
    }

    private void rotaOpoLis(LocalTime curfewStart, LocalTime curfewEnd) {
        Airport opo = new Airport(new IataCode("OPO"), "Sá Carneiro", "Porto", "Portugal", "Europe/Lisbon", "OPERATIONAL");
        opo.updateOperationalConstraints("CAT_III", 10, curfewStart, curfewEnd);
        Route route = new Route();
        route.setOriginAirport(airports.save(opo));
        route.setDestinationAirport(airports.save(new Airport(new IataCode("LIS"), "Humberto Delgado", "Lisboa",
                "Portugal", "Europe/Lisbon", "OPERATIONAL")));
        routes.save(route);
    }

    private MessageAndMetadata reserve(String departure) {
        Message reply = new T2MessageHarness(sfoT2UseCase, messageConverter).reserve("""
                {"sagaId":"%s","messageId":"%s","originIata":"OPO","destinationIata":"LIS","scheduledDeparture":"%s","aircraftCategory":"CAT_II"}"""
                .formatted(UUID.randomUUID(), UUID.randomUUID(), departure));
        return new MessageAndMetadata(reply.getBody(), Map.of("contentType", reply.getMessageProperties().getContentType()));
    }
}

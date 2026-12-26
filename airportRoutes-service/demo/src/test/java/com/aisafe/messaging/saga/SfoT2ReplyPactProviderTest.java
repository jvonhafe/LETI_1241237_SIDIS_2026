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
import com.aisafe.config.RabbitMQConfig;
import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Variante D1: verifica, do lado do provider, o contrato das respostas de T2 (fila sfo.t2.replies).
 *
 * As mensagens não são construídas à mão: o comando passa pelo SfoSagaCommandConsumer e pelo SfoT2UseCase reais, e a
 * resposta é serializada pelo MessageConverter de produção.
 *
 * PROVISÓRIO: o pact em src/test/resources/pacts foi escrito aqui, porque o consumidor (flight-ops-service, a
 * confirmar) ainda não gerou o dele. Quando existir, substituir o ficheiro ou trocar @PactFolder por @PactBroker.
 */
@Provider("airport-routes-service")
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

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private Long routeId;

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void verificaContrato(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @BeforeEach
    void setUp(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of(getClass().getPackageName())));
    }

    @State("existe uma rota ativa OPO-LIS com slots disponíveis e curfew entre as 23:00 e as 06:00")
    void rotaAtivaComCurfew() {
        Airport opo = new Airport(new IataCode("OPO"), "Sá Carneiro", "Porto", "Portugal", "Europe/Lisbon", "OPERATIONAL");
        opo.updateOperationalConstraints("CAT_III", 10, LocalTime.of(23, 0), LocalTime.of(6, 0));
        Route route = new Route();
        route.setOriginAirport(airports.save(opo));
        route.setDestinationAirport(airports.save(new Airport(new IataCode("LIS"), "Humberto Delgado", "Lisboa",
                "Portugal", "Europe/Lisbon", "OPERATIONAL")));
        routeId = routes.save(route).getId();
    }

    @PactVerifyProvider("resposta T2_RESERVE aprovada")
    MessageAndMetadata reservaAprovada() {
        return publishedReply(() -> reserve(UUID.randomUUID().toString(), "2026-12-29T14:30:00Z"));
    }

    @PactVerifyProvider("resposta T2_RESERVE rejeitada por night curfew")
    MessageAndMetadata reservaRejeitadaPorCurfew() {
        return publishedReply(() -> reserve(UUID.randomUUID().toString(), "2026-12-29T02:30:00Z"));
    }

    @PactVerifyProvider("resposta T2_RELEASE")
    MessageAndMetadata slotLibertado() {
        String sagaId = UUID.randomUUID().toString();
        sfoT2UseCase.reserveRouteAndSlot(reserveCommand(sagaId, "2026-12-29T14:30:00Z"));
        return publishedReply(() -> consumer().handleRelease(
                new ReleaseSlotCommand(UUID.randomUUID().toString(), sagaId, "TP1234", "T3 falhou")));
    }

    private void reserve(String sagaId, String departure) {
        consumer().handleReserve(reserveCommand(sagaId, departure));
    }

    private ReserveRouteAndSlotCommand reserveCommand(String sagaId, String departure) {
        return new ReserveRouteAndSlotCommand(UUID.randomUUID().toString(), sagaId, "TP1234", routeId, "CAT_II",
                Instant.parse(departure));
    }

    private SfoSagaCommandConsumer consumer() {
        return new SfoSagaCommandConsumer(sfoT2UseCase, rabbitTemplate);
    }

    /** Executa o comando e devolve a mensagem AMQP tal como seria publicada. */
    private MessageAndMetadata publishedReply(Runnable command) {
        command.run();
        ArgumentCaptor<Object> reply = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(eq("aisafe.saga.exchange"), eq("sfo.t2.reply"), reply.capture());
        assertEquals("sfo.t2.replies", RabbitMQConfig.SFO_T2_REPLY_QUEUE);

        Message message = messageConverter.toMessage(reply.getValue(), new MessageProperties());
        MessageProperties properties = message.getMessageProperties();
        assertEquals("com.aisafe.messaging.saga.RouteAndSlotReply", properties.getHeader("__TypeId__"));
        return new MessageAndMetadata(message.getBody(), Map.of("contentType", properties.getContentType()));
    }
}

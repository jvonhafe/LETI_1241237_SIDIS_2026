package com.aisafe.pact;

import au.com.dius.pact.consumer.MessagePactBuilder;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.consumer.junit5.ProviderType;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.annotations.Pact;
import au.com.dius.pact.core.model.messaging.Message;
import au.com.dius.pact.core.model.messaging.MessagePact;
import com.aisafe.messaging.saga.RouteAndSlotReplyDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "airportRoutes-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V3)
public class T2ReplyPactConsumerTest {

    @Pact(consumer = "flight-ops-service")
    public MessagePact t2ReserveApprovedPact(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .stringType("sagaId", "saga-123")
                .stringType("messageId", "msg-456")
                .stringValue("commandType", "T2_RESERVE")
                .booleanType("approved", true)
                .nullValue("reason")
                .stringType("originIata", "OPO")
                .stringType("destinationIata", "LIS")
                .datetime("occurredAt", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

        return builder
                .given("Route and slot available for OPO to LIS")
                .expectsToReceive("sfo.t2.reply approved event")
                .withMetadata(Map.of("contentType", "application/json"))
                .withContent(body)
                .toPact();
    }

    @Pact(consumer = "flight-ops-service")
    public MessagePact t2ReserveRejectedPact(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .stringType("sagaId", "saga-789")
                .stringType("messageId", "msg-999")
                .stringValue("commandType", "T2_RESERVE")
                .booleanType("approved", false)
                .stringType("reason", "R0: night curfew violation")
                .stringType("originIata", "OPO")
                .stringType("destinationIata", "LIS")
                .datetime("occurredAt", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

        return builder
                .given("Night curfew active for OPO departure")
                .expectsToReceive("sfo.t2.reply rejected event")
                .withMetadata(Map.of("contentType", "application/json"))
                .withContent(body)
                .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "t2ReserveApprovedPact")
    void testConsumeT2ApprovedReply(List<Message> messages) throws Exception {
        assertFalse(messages.isEmpty());
        String payload = messages.get(0).contentsAsString();

        ObjectMapper mapper = new ObjectMapper();
        mapper.findAndRegisterModules();

        RouteAndSlotReplyDTO dto = mapper.readValue(payload, RouteAndSlotReplyDTO.class);

        assertNotNull(dto.sagaId());
        assertNotNull(dto.messageId());
        assertEquals("T2_RESERVE", dto.commandType());
        assertTrue(dto.approved());
        assertEquals("OPO", dto.originIata());
        assertEquals("LIS", dto.destinationIata());
        assertNotNull(dto.occurredAt());
    }

    @Test
    @PactTestFor(pactMethod = "t2ReserveRejectedPact")
    void testConsumeT2RejectedReply(List<Message> messages) throws Exception {
        assertFalse(messages.isEmpty());
        String payload = messages.get(0).contentsAsString();

        ObjectMapper mapper = new ObjectMapper();
        mapper.findAndRegisterModules();

        RouteAndSlotReplyDTO dto = mapper.readValue(payload, RouteAndSlotReplyDTO.class);

        assertNotNull(dto.sagaId());
        assertNotNull(dto.messageId());
        assertEquals("T2_RESERVE", dto.commandType());
        assertFalse(dto.approved());
        assertNotNull(dto.reason());
        assertEquals("OPO", dto.originIata());
        assertEquals("LIS", dto.destinationIata());
        assertNotNull(dto.occurredAt());
    }
}
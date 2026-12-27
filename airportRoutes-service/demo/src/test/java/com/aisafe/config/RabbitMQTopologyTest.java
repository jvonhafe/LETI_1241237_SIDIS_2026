package com.aisafe.config;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O broker recusa declarações diferentes do mesmo nome: estas têm de ser iguais às do flight-ops-service. */
@SpringBootTest
@ActiveProfiles("test")
class RabbitMQTopologyTest {

    @Autowired
    private TopicExchange sagaExchange;
    @Autowired
    private Queue sfoT2ReplyQueue;
    @Autowired
    private Binding sfoT2ReplyBinding;

    @Test
    void exchangeDaSagaETopicDuravel() {
        assertEquals("aisafe.saga.exchange", sagaExchange.getName());
        assertEquals("topic", sagaExchange.getType());
        assertTrue(sagaExchange.isDurable());
        assertFalse(sagaExchange.isAutoDelete());
    }

    @Test
    void filaDeRespostasTemOsArgumentosDoFlightOps() {
        assertEquals("sfo.t2.replies", sfoT2ReplyQueue.getName());
        assertTrue(sfoT2ReplyQueue.isDurable());
        assertEquals(Map.of(
                "x-dead-letter-exchange", "aisafe.saga.dlx",
                "x-dead-letter-routing-key", "sfo.t2.replies.dlq"), sfoT2ReplyQueue.getArguments());
        assertEquals("aisafe.saga.exchange", sfoT2ReplyBinding.getExchange());
        assertEquals("sfo.t2.reply", sfoT2ReplyBinding.getRoutingKey());
    }
}

package com.aisafe.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    // Eventos de domínio (CQRS / Pub-Sub do P2)
    public static final String EXCHANGE_NAME = "aisafe.domain.exchange";

    // Saga SFO (Comandos, Respostas e DLQ do P3)
    public static final String SAGA_EXCHANGE = "aisafe.saga.exchange";
    public static final String SAGA_DLX = "aisafe.saga.dlx";

    public static final String SFO_T2_RESERVE_QUEUE = "sfo.t2.reserve.commands";
    public static final String SFO_T2_RELEASE_QUEUE = "sfo.t2.release.commands";
    public static final String SFO_T2_REPLY_QUEUE = "sfo.t2.replies";
    public static final String SFO_T2_DLQ = "sfo.t2.commands.dlq";

    public static final String SFO_T2_RESERVE_ROUTING_KEY = "sfo.t2.reserve";
    public static final String SFO_T2_RELEASE_ROUTING_KEY = "sfo.t2.release";
    public static final String SFO_T2_REPLY_ROUTING_KEY = "sfo.t2.reply";
    public static final String SFO_T2_DLQ_ROUTING_KEY = "sfo.t2.dlq";
    public static final String SFO_T2_REPLY_DLQ_ROUTING_KEY = "sfo.t2.replies.dlq";

    @Value("${server.port:8091}")
    private String serverPort;

    // 1. Mantém a fila original intacta para o HelloConsumer
    @Bean
    public Queue helloQueue() {
        return new Queue("hello-queue", true);
    }

    // 2. Exchange principal para eventos de domínio (CQRS e comunicação entre serviços)
    @Bean
    public TopicExchange domainExchange() {
        return new TopicExchange(EXCHANGE_NAME, true, false);
    }

    // 3. Fila exclusiva por instância (ex: airport-routes.sync.8091 e airport-routes.sync.8092)
    @Bean
    public Queue instanceSyncQueue() {
        return QueueBuilder.durable("airport-routes.sync." + serverPort).build();
    }

    @Bean
    public Binding routeBinding(Queue instanceSyncQueue, TopicExchange domainExchange) {
        return BindingBuilder.bind(instanceSyncQueue).to(domainExchange).with("route.#");
    }

    @Bean
    public Binding airportBinding(Queue instanceSyncQueue, TopicExchange domainExchange) {
        return BindingBuilder.bind(instanceSyncQueue).to(domainExchange).with("airport.#");
    }

    // 4. Exchanges da Saga SFO e Dead-Letter Exchange (DLX)
    @Bean
    public TopicExchange sagaExchange() {
        return new TopicExchange(SAGA_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange sagaDeadLetterExchange() {
        return new DirectExchange(SAGA_DLX, true, false);
    }

    // 5. Filas partilhadas de comandos T2 (competing consumers) + DLQ
    @Bean
    public Queue sfoT2ReserveQueue() {
        return QueueBuilder.durable(SFO_T2_RESERVE_QUEUE)
                .deadLetterExchange(SAGA_DLX)
                .deadLetterRoutingKey(SFO_T2_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue sfoT2ReleaseQueue() {
        return QueueBuilder.durable(SFO_T2_RELEASE_QUEUE)
                .deadLetterExchange(SAGA_DLX)
                .deadLetterRoutingKey(SFO_T2_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue sfoT2ReplyQueue() {
        return QueueBuilder.durable(SFO_T2_REPLY_QUEUE)
                .deadLetterExchange(SAGA_DLX)
                .deadLetterRoutingKey(SFO_T2_REPLY_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue sfoT2DeadLetterQueue() {
        return QueueBuilder.durable(SFO_T2_DLQ).build();
    }

    @Bean
    public Binding sfoT2ReserveBinding(Queue sfoT2ReserveQueue, TopicExchange sagaExchange) {
        return BindingBuilder.bind(sfoT2ReserveQueue).to(sagaExchange).with(SFO_T2_RESERVE_ROUTING_KEY);
    }

    @Bean
    public Binding sfoT2ReleaseBinding(Queue sfoT2ReleaseQueue, TopicExchange sagaExchange) {
        return BindingBuilder.bind(sfoT2ReleaseQueue).to(sagaExchange).with(SFO_T2_RELEASE_ROUTING_KEY);
    }

    @Bean
    public Binding sfoT2ReplyBinding(Queue sfoT2ReplyQueue, TopicExchange sagaExchange) {
        return BindingBuilder.bind(sfoT2ReplyQueue).to(sagaExchange).with(SFO_T2_REPLY_ROUTING_KEY);
    }

    @Bean
    public Binding sfoT2DlqBinding(Queue sfoT2DeadLetterQueue, DirectExchange sagaDeadLetterExchange) {
        return BindingBuilder.bind(sfoT2DeadLetterQueue).to(sagaDeadLetterExchange).with(SFO_T2_DLQ_ROUTING_KEY);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}

package com.aisafe.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    // ===== Eventos de dominio / CQRS =====
    public static final String FLIGHT_EXCHANGE = "flight.events.exchange";

    // ===== Saga SFO (T2 e T3) =====
    public static final String SAGA_EXCHANGE = "aisafe.saga.exchange";
    public static final String DLQ_EXCHANGE = "aisafe.saga.dlx";

    public static final String T2_RESERVE_KEY = "sfo.t2.reserve";
    public static final String T2_RELEASE_KEY = "sfo.t2.release";
    public static final String T2_REPLY_QUEUE = "sfo.t2.replies";
    public static final String T2_REPLY_KEY = "sfo.t2.reply";
    public static final String T2_REPLY_DLQ = "sfo.t2.replies.dlq";

    public static final String T3_RESERVE_KEY = "sfo.t3.reserve";
    public static final String T3_RELEASE_KEY = "sfo.t3.release";
    public static final String T3_REPLY_QUEUE = "sfo.t3.replies";
    public static final String T3_REPLY_KEY = "sfo.t3.reply";
    public static final String T3_REPLY_DLQ = "sfo.t3.replies.dlq";

    // --- CQRS ---
    @Bean
    public FanoutExchange flightExchange() {
        return new FanoutExchange(FLIGHT_EXCHANGE);
    }

    @Bean
    public Queue flightSyncQueue() {
        return new Queue("flight.sync." + java.util.UUID.randomUUID(), false, true, true);
    }

    @Bean
    public Binding flightBinding(FanoutExchange flightExchange, Queue flightSyncQueue) {
        return BindingBuilder.bind(flightSyncQueue).to(flightExchange);
    }

    // --- Saga SFO ---
    @Bean
    public TopicExchange sagaExchange() {
        return new TopicExchange(SAGA_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLQ_EXCHANGE, true, false);
    }

    @Bean
    public Queue t2RepliesQueue() {
        return QueueBuilder.durable(T2_REPLY_QUEUE)
                .withArgument("x-dead-letter-exchange", DLQ_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", T2_REPLY_DLQ)
                .build();
    }

    @Bean
    public Queue t3RepliesQueue() {
        // Sem DLX para coincidir com a declaracao em aircraft-service
        return QueueBuilder.durable(T3_REPLY_QUEUE).build();
    }

    @Bean
    public Queue t2RepliesDlqQueue() {
        return QueueBuilder.durable(T2_REPLY_DLQ).build();
    }

    @Bean
    public Queue t3RepliesDlqQueue() {
        return QueueBuilder.durable(T3_REPLY_DLQ).build();
    }

    @Bean
    public Binding bindT2Replies(Queue t2RepliesQueue, TopicExchange sagaExchange) {
        return BindingBuilder.bind(t2RepliesQueue).to(sagaExchange).with(T2_REPLY_KEY);
    }

    @Bean
    public Binding bindT3Replies(Queue t3RepliesQueue, TopicExchange sagaExchange) {
        return BindingBuilder.bind(t3RepliesQueue).to(sagaExchange).with(T3_REPLY_KEY);
    }

    @Bean
    public Binding bindT2RepliesDlq(Queue t2RepliesDlqQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(t2RepliesDlqQueue).to(deadLetterExchange).with(T2_REPLY_DLQ);
    }

    @Bean
    public Binding bindT3RepliesDlq(Queue t3RepliesDlqQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(t3RepliesDlqQueue).to(deadLetterExchange).with(T3_REPLY_DLQ);
    }

    // --- Conversor JSON + RabbitTemplate ---
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter());
        return template;
    }
}
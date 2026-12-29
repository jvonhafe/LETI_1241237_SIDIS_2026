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

    public static final String AIRCRAFT_EXCHANGE = "aircraft.events.exchange";

    @Bean
    public FanoutExchange aircraftExchange() {
        return new FanoutExchange(AIRCRAFT_EXCHANGE);
    }

    @Bean
    public Queue aircraftSyncQueue() {
        AnonymousQueue q = new AnonymousQueue();
        q.setLeaderLocator(null);
        return q;
    }

    @Bean
    public Binding binding(FanoutExchange aircraftExchange, Queue aircraftSyncQueue) {
        return BindingBuilder.bind(aircraftSyncQueue).to(aircraftExchange);
    }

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

    public static final String MODEL_EXCHANGE = "aircraft.model.events.exchange";
    public static final String MAINTENANCE_EXCHANGE = "maintenance.events.exchange";

    //aircraft model
    @Bean
    public FanoutExchange modelExchange() {
        return new FanoutExchange(MODEL_EXCHANGE);
    }

    @Bean
    public Queue modelSyncQueue() {
        AnonymousQueue q = new AnonymousQueue();
        q.setLeaderLocator(null);
        return q;
    }

    @Bean
    public Binding modelBinding(FanoutExchange modelExchange, Queue modelSyncQueue) {
        return BindingBuilder.bind(modelSyncQueue).to(modelExchange);
    }

    //maintenance
    @Bean
    public FanoutExchange maintenanceExchange() {
        return new FanoutExchange(MAINTENANCE_EXCHANGE);
    }

    @Bean
    public Queue maintenanceSyncQueue() {
        AnonymousQueue q = new AnonymousQueue();
        q.setLeaderLocator(null);
        return q;
    }

    @Bean
    public Binding maintenanceBinding(FanoutExchange maintenanceExchange, Queue maintenanceSyncQueue) {
        return BindingBuilder.bind(maintenanceSyncQueue).to(maintenanceExchange);
    }

    //WP1 / WP3: Saga SFO + DLQ
    public static final String SAGA_EXCHANGE = "aisafe.saga.exchange";
    public static final String SAGA_DLX = "aisafe.saga.dlx";

    public static final String SFO_T3_RESERVE_QUEUE = "sfo.t3.reserve";
    public static final String SFO_T3_RELEASE_QUEUE = "sfo.t3.release";
    public static final String SFO_T3_REPLIES_QUEUE = "sfo.t3.replies";
    public static final String SFO_T3_DLQ = "sfo.t3.commands.dlq";

    public static final String SFO_T3_RESERVE_KEY = "sfo.t3.reserve";
    public static final String SFO_T3_RELEASE_KEY = "sfo.t3.release";
    public static final String SFO_T3_REPLY_KEY = "sfo.t3.reply";
    public static final String SFO_T3_DLQ_KEY = "sfo.t3.dlq";

    @Bean
    public TopicExchange sagaExchange() {
        return new TopicExchange(SAGA_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange sagaDeadLetterExchange() {
        return new DirectExchange(SAGA_DLX, true, false);
    }

    @Bean
    public Queue sfoT3ReserveQueue() {
        return QueueBuilder.durable(SFO_T3_RESERVE_QUEUE)
                .withArgument("x-dead-letter-exchange", SAGA_DLX)
                .withArgument("x-dead-letter-routing-key", SFO_T3_DLQ_KEY)
                .build();
    }

    @Bean
    public Queue sfoT3ReleaseQueue() {
        return QueueBuilder.durable(SFO_T3_RELEASE_QUEUE)
                .withArgument("x-dead-letter-exchange", SAGA_DLX)
                .withArgument("x-dead-letter-routing-key", SFO_T3_DLQ_KEY)
                .build();
    }

    @Bean
    public Queue sfoT3RepliesQueue() {
        return QueueBuilder.durable(SFO_T3_REPLIES_QUEUE).build();
    }

    @Bean
    public Queue sfoT3DeadLetterQueue() {
        return QueueBuilder.durable(SFO_T3_DLQ).build();
    }

    @Bean
    public Binding sfoT3ReserveBinding(TopicExchange sagaExchange, Queue sfoT3ReserveQueue) {
        return BindingBuilder.bind(sfoT3ReserveQueue).to(sagaExchange).with(SFO_T3_RESERVE_KEY);
    }

    @Bean
    public Binding sfoT3ReleaseBinding(TopicExchange sagaExchange, Queue sfoT3ReleaseQueue) {
        return BindingBuilder.bind(sfoT3ReleaseQueue).to(sagaExchange).with(SFO_T3_RELEASE_KEY);
    }

    @Bean
    public Binding sfoT3RepliesBinding(TopicExchange sagaExchange, Queue sfoT3RepliesQueue) {
        return BindingBuilder.bind(sfoT3RepliesQueue).to(sagaExchange).with(SFO_T3_REPLY_KEY);
    }

    @Bean
    public Binding sfoT3DlqBinding(DirectExchange sagaDeadLetterExchange, Queue sfoT3DeadLetterQueue) {
        return BindingBuilder.bind(sfoT3DeadLetterQueue).to(sagaDeadLetterExchange).with(SFO_T3_DLQ_KEY);
    }
}
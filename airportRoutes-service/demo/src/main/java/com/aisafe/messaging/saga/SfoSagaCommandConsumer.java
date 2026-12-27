package com.aisafe.messaging.saga;

import com.aisafe.application.usecase.SfoT2UseCase;
import com.aisafe.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SfoSagaCommandConsumer {

    private static final Logger log = LoggerFactory.getLogger(SfoSagaCommandConsumer.class);

    private final SfoT2UseCase sfoT2UseCase;
    private final RabbitTemplate rabbitTemplate;

    public SfoSagaCommandConsumer(SfoT2UseCase sfoT2UseCase, RabbitTemplate rabbitTemplate) {
        this.sfoT2UseCase = sfoT2UseCase;
        this.rabbitTemplate = rabbitTemplate;
    }

    @RabbitListener(queues = RabbitMQConfig.SFO_T2_RESERVE_QUEUE)
    public void handleReserve(ReserveRouteAndSlotCommand cmd) {
        if (cmd != null && !isBlank(cmd.sagaId())) {
            MDC.put("sagaId", cmd.sagaId());
        }
        try {
            if (cmd == null || isBlank(cmd.messageId()) || isBlank(cmd.sagaId())
                    || !cmd.identifiesRoute() || cmd.departureTimeUtc() == null
                    || isBlank(cmd.aircraftCategory())) {
                log.warn("Invalid ReserveRouteAndSlotCommand payload received; routing to DLQ.");
                throw new AmqpRejectAndDontRequeueException("Invalid ReserveRouteAndSlotCommand payload -> DLQ");
            }

            Optional<RouteAndSlotReply> reply = sfoT2UseCase.reserveRouteAndSlot(cmd);
            if (reply.isEmpty()) {
                log.info("Duplicate T2 reserve command ignored: messageId={}, sagaId={}", cmd.messageId(), cmd.sagaId());
                return;
            }
            rabbitTemplate.convertAndSend(RabbitMQConfig.SAGA_EXCHANGE, RabbitMQConfig.SFO_T2_REPLY_ROUTING_KEY, reply.get());
            log.info("T2 reserve processed: sagaId={}, status={}, reasonCode={}",
                    cmd.sagaId(), reply.get().status(), reply.get().reasonCode());
        } catch (DataIntegrityViolationException ex) {
            // Dois pods/threads receberam exatamente o mesmo messageId em paralelo
            log.info("Concurrent duplicate T2 reserve ignored: messageId={}, sagaId={}", cmd.messageId(), cmd.sagaId());
        } finally {
            MDC.remove("sagaId");
        }
    }

    @RabbitListener(queues = RabbitMQConfig.SFO_T2_RELEASE_QUEUE)
    public void handleRelease(ReleaseSlotCommand cmd) {
        if (cmd != null && !isBlank(cmd.sagaId())) {
            MDC.put("sagaId", cmd.sagaId());
        }
        try {
            if (cmd == null || isBlank(cmd.messageId()) || isBlank(cmd.sagaId())) {
                log.warn("Invalid ReleaseSlotCommand payload received; routing to DLQ.");
                throw new AmqpRejectAndDontRequeueException("Invalid ReleaseSlotCommand payload -> DLQ");
            }

            Optional<RouteAndSlotReply> reply = sfoT2UseCase.releaseSlot(cmd);
            if (reply.isEmpty()) {
                log.info("Duplicate T2 release command ignored: messageId={}, sagaId={}", cmd.messageId(), cmd.sagaId());
                return;
            }
            rabbitTemplate.convertAndSend(RabbitMQConfig.SAGA_EXCHANGE, RabbitMQConfig.SFO_T2_REPLY_ROUTING_KEY, reply.get());
            log.info("T2 release processed: sagaId={}, status={}", cmd.sagaId(), reply.get().status());
        } catch (DataIntegrityViolationException ex) {
            log.info("Concurrent duplicate T2 release ignored: messageId={}, sagaId={}", cmd.messageId(), cmd.sagaId());
        } finally {
            MDC.remove("sagaId");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

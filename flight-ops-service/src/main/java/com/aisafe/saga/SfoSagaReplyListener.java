package com.aisafe.saga;

import com.aisafe.config.RabbitMQConfig;
import com.aisafe.messaging.saga.AircraftReservationReplyDTO;
import com.aisafe.messaging.saga.RouteAndSlotReplyDTO;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SfoSagaReplyListener {

    private final ProcessedSagaMessageRepository processedRepo;
    private final SfoSagaOrchestrator orchestrator;

    public SfoSagaReplyListener(ProcessedSagaMessageRepository processedRepo,
                                SfoSagaOrchestrator orchestrator) {
        this.processedRepo = processedRepo;
        this.orchestrator = orchestrator;
    }

    @RabbitListener(queues = RabbitMQConfig.T2_REPLY_QUEUE)
    @Transactional
    public void onT2Reply(RouteAndSlotReplyDTO reply) {
        String key = (reply.messageId() != null)
                ? reply.messageId()
                : reply.sagaId() + ":" + reply.commandType();

        if (processedRepo.existsById(key)) {
            return; // Mensagem duplicada: ignora sem alterar o estado
        }
        processedRepo.save(new ProcessedSagaMessage(key, reply.sagaId(), "T2"));
        orchestrator.handleT2Reply(reply);
    }

    @RabbitListener(queues = RabbitMQConfig.T3_REPLY_QUEUE)
    @Transactional
    public void onT3Reply(AircraftReservationReplyDTO reply) {
        String key = (reply.messageId() != null)
                ? reply.messageId()
                : reply.sagaId() + ":" + reply.commandType();

        if (processedRepo.existsById(key)) {
            return;
        }
        processedRepo.save(new ProcessedSagaMessage(key, reply.sagaId(), "T3"));
        orchestrator.handleT3Reply(reply);
    }
}
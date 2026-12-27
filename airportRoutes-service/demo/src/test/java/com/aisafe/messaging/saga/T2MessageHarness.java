package com.aisafe.messaging.saga;

import com.aisafe.application.usecase.SfoT2UseCase;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.MessageConverter;

import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Faz o percurso de uma mensagem T2 sem broker: JSON recebido, conversor de produção, consumer e use case reais, e a
 * resposta convertida nos bytes que iriam para a fila. Só o envio (RabbitTemplate) é simulado.
 */
class T2MessageHarness {

    private final SfoT2UseCase useCase;
    private final MessageConverter converter;

    T2MessageHarness(SfoT2UseCase useCase, MessageConverter converter) {
        this.useCase = useCase;
        this.converter = converter;
    }

    Message reserve(String json) {
        ReserveRouteAndSlotCommand command = read(json, ReserveRouteAndSlotCommand.class, "ReserveRouteAndSlotCommandDTO");
        RabbitTemplate template = mock(RabbitTemplate.class);
        new SfoSagaCommandConsumer(useCase, template).handleReserve(command);
        return published(template);
    }

    Message release(String json) {
        ReleaseSlotCommand command = read(json, ReleaseSlotCommand.class, "ReleaseSlotCommandDTO");
        RabbitTemplate template = mock(RabbitTemplate.class);
        new SfoSagaCommandConsumer(useCase, template).handleRelease(command);
        return published(template);
    }

    /** Entrega um comando inválido: a exceção é a que manda a mensagem para a DLQ, e não pode sair resposta. */
    void reserveExpectingDlq(String json) {
        ReserveRouteAndSlotCommand command = read(json, ReserveRouteAndSlotCommand.class, "ReserveRouteAndSlotCommandDTO");
        RabbitTemplate template = mock(RabbitTemplate.class);
        try {
            new SfoSagaCommandConsumer(useCase, template).handleReserve(command);
        } finally {
            verifyNoInteractions(template);
        }
    }

    private Message published(RabbitTemplate template) {
        ArgumentCaptor<Object> reply = ArgumentCaptor.forClass(Object.class);
        verify(template).convertAndSend(eq("aisafe.saga.exchange"), eq("sfo.t2.reply"), reply.capture());
        return converter.toMessage(reply.getValue(), new MessageProperties());
    }

    /** Como o @RabbitListener: o tipo vem do parâmetro, e o __TypeId__ do flight-ops-service é ignorado. */
    private <T> T read(String json, Class<T> type, String senderType) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "com.aisafe.messaging.saga." + senderType);
        properties.setInferredArgumentType(type);
        return type.cast(converter.fromMessage(new Message(json.getBytes(StandardCharsets.UTF_8), properties)));
    }
}

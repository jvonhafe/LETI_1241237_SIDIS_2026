package com.aisafe.saga;

import com.aisafe.config.RabbitMQConfig;
import com.aisafe.eventsourcing.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class AircraftSagaT3Test {

    @Autowired
    private AircraftSagaListener sagaListener;

    @Autowired
    private AircraftEventStoreService eventStoreService;

    @Autowired
    private AircraftEventStoreRepository eventRepository;

    @Autowired
    private AircraftSnapshotRepository snapshotRepository;

    @Autowired
    private ProcessedSagaMessageRepository processedRepository;

    @MockitoBean
    private RabbitTemplate rabbitTemplate;

    @BeforeEach
    void setup() {
        processedRepository.deleteAll();
        snapshotRepository.deleteAll();
        eventRepository.deleteAll();
        reset(rabbitTemplate);

        eventStoreService.appendEvent("CS-TQA", 0L, AircraftEventType.AIRCRAFT_REGISTERED,
                Map.of("modelId", "A320", "manufacturingDate", "2020-01-01", "status", "ACTIVE"), null);
    }

    @Test
    void shouldEnforce33MinuteTurnaroundAndAllowReleaseCompensation() {
        // Voo 1: 09:00 -> 10:00 (sucesso)
        sagaListener.handleReserve(new AircraftReserveCommand(
                "msg-1", "saga-1", "TP101", "CS-TQA",
                Instant.parse("2027-01-10T09:00:00Z"),
                Instant.parse("2027-01-10T10:00:00Z")
        ));
        assertEquals("APPROVED", captureLastReply().status());

        // Voo 2: 10:32 -> 11:30 (só 32 min de turnaround -> tem de falhar para G=3, mínimo 33 min)
        reset(rabbitTemplate);
        sagaListener.handleReserve(new AircraftReserveCommand(
                "msg-2", "saga-2", "TP102", "CS-TQA",
                Instant.parse("2027-01-10T10:32:00Z"),
                Instant.parse("2027-01-10T11:30:00Z")
        ));
        AircraftSagaReply rejectedReply = captureLastReply();
        assertEquals("REJECTED", rejectedReply.status());
        assertEquals("TURNAROUND_CONFLICT", rejectedReply.reasonCode());

        // Voo 3: 10:33 -> 11:30 (exatamente 33 min de turnaround -> sucesso)
        reset(rabbitTemplate);
        sagaListener.handleReserve(new AircraftReserveCommand(
                "msg-3", "saga-3", "TP103", "CS-TQA",
                Instant.parse("2027-01-10T10:33:00Z"),
                Instant.parse("2027-01-10T11:30:00Z")
        ));
        assertEquals("APPROVED", captureLastReply().status());

        // Compensação C3 da saga-1 (liberta 09:00 -> 10:00)
        reset(rabbitTemplate);
        sagaListener.handleRelease(new AircraftReleaseCommand("msg-rel-1", "saga-1", "CS-TQA"));
        assertEquals("RELEASED", captureLastReply().status());

        // Agora 09:15 -> 09:45 já pode ser reservado porque a saga-1 foi compensada
        reset(rabbitTemplate);
        sagaListener.handleReserve(new AircraftReserveCommand(
                "msg-4", "saga-4", "TP104", "CS-TQA",
                Instant.parse("2027-01-10T09:15:00Z"),
                Instant.parse("2027-01-10T09:45:00Z")
        ));
        assertEquals("APPROVED", captureLastReply().status());
    }

    @Test
    void shouldBeIdempotentOnDuplicateMessageId() {
        AircraftReserveCommand cmd = new AircraftReserveCommand(
                "msg-dup-1", "saga-dup-1", "TP200", "CS-TQA",
                Instant.parse("2027-01-11T12:00:00Z"),
                Instant.parse("2027-01-11T13:00:00Z")
        );

        sagaListener.handleReserve(cmd);
        long versionAfterFirst = eventStoreService.loadAggregate("CS-TQA").getVersion();

        // Entregar exatamente a mesma mensagem outra vez
        sagaListener.handleReserve(cmd);
        long versionAfterDuplicate = eventStoreService.loadAggregate("CS-TQA").getVersion();

        assertEquals(versionAfterFirst, versionAfterDuplicate,
                "Mensagem duplicada não pode anexar novos eventos ao Event Store");
    }

    private AircraftSagaReply captureLastReply() {
        ArgumentCaptor<AircraftSagaReply> captor = ArgumentCaptor.forClass(AircraftSagaReply.class);
        verify(rabbitTemplate, atLeastOnce()).convertAndSend(
                eq(RabbitMQConfig.SAGA_EXCHANGE),
                eq(RabbitMQConfig.SFO_T3_REPLY_KEY),
                captor.capture()
        );
        return captor.getValue();
    }
}
package com.aisafe.eventsourcing;

import com.aisafe.cqrs.query.AircraftReadModel;
import com.aisafe.cqrs.query.AircraftReadModelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class AircraftEventSourcingTest {

    @Autowired
    private AircraftEventStoreService eventStoreService;

    @Autowired
    private AircraftEventStoreRepository eventRepository;

    @Autowired
    private AircraftSnapshotRepository snapshotRepository;

    @Autowired
    private AircraftReadModelRepository readModelRepository;

    @MockitoBean
    private RabbitTemplate rabbitTemplate;

    @BeforeEach
    void cleanUp() {
        snapshotRepository.deleteAll();
        eventRepository.deleteAll();
        readModelRepository.deleteAll();
    }

    @Test
    void shouldCreateSnapshotEvery8EventsAndSupportTemporalQueryAndRebuild() throws InterruptedException {
        String reg = "CS-TQA";

        //evento 1: Registo
        eventStoreService.appendEvent(reg, 0L, AircraftEventType.AIRCRAFT_REGISTERED,
                Map.of("modelId", "A320", "manufacturingDate", "2020-05-01", "status", "ACTIVE"), null);

        Thread.sleep(25);
        Instant afterRegister = Instant.now();
        Thread.sleep(25);

        //evento 2: Grounded
        eventStoreService.appendEvent(reg, 1L, AircraftEventType.AIRCRAFT_GROUNDED,
                Map.of("status", "GROUNDED"), null);

        //eventos 3 a 8 (no 8.º evento tem de gravar snapshot para G=3 -> N=8)
        for (long v = 2; v < 8; v++) {
            String st = (v % 2 == 0) ? "ACTIVE" : "UNDER_MAINTENANCE";
            eventStoreService.appendEvent(reg, v, AircraftEventType.AIRCRAFT_STATUS_CHANGED,
                    Map.of("status", st), null);
        }

        // 1. Verificar snapshot na versão 8
        Optional<AircraftSnapshot> snap = snapshotRepository.findTopByAggregateIdOrderByVersionDesc(reg);
        assertTrue(snap.isPresent(), "Devia existir um snapshot no evento 8");
        assertEquals(8L, snap.get().getVersion());

        // 2. Verificar evento 9 reconstruído a partir do snapshot 8 + evento 9
        eventStoreService.appendEvent(reg, 8L, AircraftEventType.AIRCRAFT_RETURNED_TO_SERVICE,
                Map.of("status", "ACTIVE"), null);
        AircraftAggregate current = eventStoreService.loadAggregate(reg);
        assertEquals(9L, current.getVersion());
        assertEquals("ACTIVE", current.getStatus());

        // 3. Verificar query temporal (no instante após registo estava ACTIVE na versão 1)
        AircraftAggregate past = eventStoreService.loadAggregateAt(reg, afterRegister);
        assertEquals(1L, past.getVersion());
        assertEquals("ACTIVE", past.getStatus());

        // 4. Verificar rebuild do Read Model CQRS a partir de zero
        readModelRepository.deleteAll();
        assertTrue(readModelRepository.findById(reg).isEmpty());

        int rebuilt = eventStoreService.rebuildAllProjections();
        assertEquals(1, rebuilt);
        AircraftReadModel rm = readModelRepository.findById(reg).orElseThrow();
        assertEquals("ACTIVE", rm.getStatus());
        assertEquals("A320", rm.getModelId());
    }

    @Test
    void shouldRejectStaleExpectedVersionWithOptimisticConcurrencyConflict() {
        String reg = "CS-TQB";
        eventStoreService.appendEvent(reg, 0L, AircraftEventType.AIRCRAFT_REGISTERED,
                Map.of("modelId", "A320", "manufacturingDate", "2021-01-01", "status", "ACTIVE"), null);

        // Tentar escrever novamente com expectedVersion = 0 (versão atual já é 1)
        assertThrows(ConcurrencyConflictException.class, () ->
                eventStoreService.appendEvent(reg, 0L, AircraftEventType.AIRCRAFT_GROUNDED,
                        Map.of("status", "GROUNDED"), null));
    }
}
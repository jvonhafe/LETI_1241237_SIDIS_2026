package com.aisafe.saga;

import com.aisafe.config.RabbitMQConfig;
import com.aisafe.messaging.saga.*;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class SfoSagaOrchestrator {

    private final SfoSagaStateRepository sagaRepo;
    private final RabbitTemplate rabbitTemplate;

    private final Counter startedCounter;
    private final Counter completedCounter;
    private final Counter compensatedCounter;
    private final Timer sagaDurationTimer;

    public SfoSagaOrchestrator(SfoSagaStateRepository sagaRepo,
                               RabbitTemplate rabbitTemplate,
                               MeterRegistry meterRegistry) {
        this.sagaRepo = sagaRepo;
        this.rabbitTemplate = rabbitTemplate;

        this.startedCounter = meterRegistry.counter("sfo.sagas.started");
        this.completedCounter = meterRegistry.counter("sfo.sagas.completed");
        this.compensatedCounter = meterRegistry.counter("sfo.sagas.compensated");
        this.sagaDurationTimer = meterRegistry.timer("sfo.sagas.duration");
    }

    /** T1 (Local): Inicia a Saga em estado T2_PENDING e envia comando T2 */
    @Transactional
    public SfoSagaState startSaga(String flightNumber,
                                  String originIata,
                                  String destinationIata,
                                  String aircraftRegistration,
                                  Instant scheduledDeparture,
                                  Instant scheduledArrival,
                                  String aircraftCategory,
                                  String initiatedBy) {
        String sagaId = UUID.randomUUID().toString();
        Instant now = Instant.now();

        SfoSagaState state = new SfoSagaState(
                sagaId, flightNumber, originIata, destinationIata,
                aircraftRegistration, scheduledDeparture, scheduledArrival,
                "T2_PENDING", initiatedBy, now
        );
        sagaRepo.save(state);
        startedCounter.increment();

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.SAGA_EXCHANGE,
                RabbitMQConfig.T2_RESERVE_KEY,
                new ReserveRouteAndSlotCommandDTO(
                        sagaId,
                        UUID.randomUUID().toString(),
                        originIata,
                        destinationIata,
                        scheduledDeparture,
                        aircraftCategory
                )
        );
        return state;
    }

    /** Resposta de T2 (airportRoutes-service) */
    @Transactional
    public void handleT2Reply(RouteAndSlotReplyDTO reply) {
        SfoSagaState state = sagaRepo.findById(reply.sagaId()).orElseThrow();

        if ("T2_RELEASE".equals(reply.commandType())) {
            state.transitionTo("COMPENSATED", "T2 slot libertado com sucesso");
            sagaRepo.save(state);
            return;
        }

        if (!reply.approved()) {
            // R0 (Night curfew) rejeitado em T2 -> compensa T1
            state.transitionTo("FAILED", "T2 rejeitado: " + reply.reason());
            sagaRepo.save(state);
            compensatedCounter.increment();
            recordDuration(state);
            return;
        }

        state.transitionTo("T3_PENDING", "T2 aprovado; a reservar aeronave");
        sagaRepo.save(state);

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.SAGA_EXCHANGE,
                RabbitMQConfig.T3_RESERVE_KEY,
                new ReserveAircraftCommandDTO(
                        UUID.randomUUID().toString(),
                        state.getSagaId(),
                        state.getFlightNumber(),
                        state.getAircraftRegistration(),
                        state.getScheduledDeparture(),
                        state.getScheduledArrival()
                )
        );
    }

    /** Resposta de T3 (aircraft-service) */
    @Transactional
    public void handleT3Reply(AircraftReservationReplyDTO reply) {
        SfoSagaState state = sagaRepo.findById(reply.sagaId()).orElseThrow();

        if ("T3_RELEASE".equals(reply.step())) {
            return;
        }

        if (!"APPROVED".equalsIgnoreCase(reply.status())) {
            // T3 rejeitado (ex.: turnaround < 33 min ou manutencao) -> compensa T2 e T1
            String reason = formatT3Reason(reply);
            state.transitionTo("COMPENSATING_T2", "T3 rejeitado: " + reason);
            sagaRepo.save(state);

            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.SAGA_EXCHANGE,
                    RabbitMQConfig.T2_RELEASE_KEY,
                    new ReleaseSlotCommandDTO(
                            state.getSagaId(),
                            UUID.randomUUID().toString(),
                            state.getOriginIata(),
                            state.getScheduledDeparture()
                    )
            );
            compensatedCounter.increment();
            recordDuration(state);
            return;
        }

        // T4 (Local): Saga concluida com sucesso
        state.transitionTo("COMPLETED", "Aeronave e slot confirmados");
        sagaRepo.save(state);
        completedCounter.increment();
        recordDuration(state);
    }

    private String formatT3Reason(AircraftReservationReplyDTO reply) {
        if (reply.reasonCode() != null && reply.reasonMessage() != null) {
            return reply.reasonCode() + " - " + reply.reasonMessage();
        }
        if (reply.reasonMessage() != null) {
            return reply.reasonMessage();
        }
        return (reply.reasonCode() != null) ? reply.reasonCode() : "sem detalhe";
    }

    private void recordDuration(SfoSagaState state) {
        sagaDurationTimer.record(Duration.between(state.getStartedAt(), Instant.now()));
    }
}
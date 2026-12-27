package com.aisafe.saga;

import com.aisafe.config.RabbitMQConfig;
import com.aisafe.core.exception.AircraftNotFoundException;
import com.aisafe.eventsourcing.AircraftAggregate;
import com.aisafe.eventsourcing.AircraftEventStoreService;
import com.aisafe.eventsourcing.AircraftEventType;
import com.aisafe.eventsourcing.ConcurrencyConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Component
public class AircraftSagaListener {

    private static final Logger LOG = LoggerFactory.getLogger(AircraftSagaListener.class);
    private static final int MAX_CONCURRENCY_RETRIES = 3;

    private final AircraftEventStoreService eventStoreService;
    private final ProcessedSagaMessageRepository processedRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final long minTurnaroundMinutes;

    public AircraftSagaListener(AircraftEventStoreService eventStoreService,
                                ProcessedSagaMessageRepository processedRepository,
                                RabbitTemplate rabbitTemplate,
                                ObjectMapper objectMapper,
                                @Value("${aisafe.saga.min-turnaround-minutes:33}") long minTurnaroundMinutes) {
        this.eventStoreService = eventStoreService;
        this.processedRepository = processedRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
        this.minTurnaroundMinutes = minTurnaroundMinutes;
    }

    @RabbitListener(queues = RabbitMQConfig.SFO_T3_RESERVE_QUEUE)
    public void handleReserve(AircraftReserveCommand cmd) {
        if (cmd == null || cmd.messageId() == null || cmd.sagaId() == null
                || cmd.aircraftRegistration() == null || cmd.departureTimeUtc() == null || cmd.arrivalTimeUtc() == null) {
            throw new IllegalArgumentException("Payload inválido no comando T3_RESERVE (vai para DLQ).");
        }

        MDC.put("sagaId", cmd.sagaId());
        try {
            Optional<ProcessedSagaMessage> duplicate = processedRepository.findById(cmd.messageId());
            if (duplicate.isPresent()) {
                LOG.info("Mensagem duplicada {} ignorada (idempotência T3_RESERVE).", cmd.messageId());
                AircraftSagaReply previousReply = objectMapper.readValue(duplicate.get().getReplyJson(), AircraftSagaReply.class);
                sendReply(previousReply);
                return;
            }

            AircraftSagaReply reply = executeReserveWithOptimisticRetry(cmd);
            saveProcessed(cmd.messageId(), cmd.sagaId(), "T3_RESERVE", reply);
            sendReply(reply);
        } finally {
            MDC.remove("sagaId");
        }
    }

    @RabbitListener(queues = RabbitMQConfig.SFO_T3_RELEASE_QUEUE)
    public void handleRelease(AircraftReleaseCommand cmd) {
        if (cmd == null || cmd.messageId() == null || cmd.sagaId() == null || cmd.aircraftRegistration() == null) {
            throw new IllegalArgumentException("Payload inválido no comando T3_RELEASE (vai para DLQ).");
        }

        MDC.put("sagaId", cmd.sagaId());
        try {
            Optional<ProcessedSagaMessage> duplicate = processedRepository.findById(cmd.messageId());
            if (duplicate.isPresent()) {
                LOG.info("Mensagem duplicada {} ignorada (idempotência T3_RELEASE).", cmd.messageId());
                AircraftSagaReply previousReply = objectMapper.readValue(duplicate.get().getReplyJson(), AircraftSagaReply.class);
                sendReply(previousReply);
                return;
            }

            String reg = cmd.aircraftRegistration().toUpperCase().trim();
            executeReleaseWithOptimisticRetry(cmd.sagaId(), reg);

            AircraftSagaReply reply = AircraftSagaReply.released(cmd.sagaId(), cmd.messageId(), reg);
            saveProcessed(cmd.messageId(), cmd.sagaId(), "T3_RELEASE", reply);
            sendReply(reply);
        } finally {
            MDC.remove("sagaId");
        }
    }

    private AircraftSagaReply executeReserveWithOptimisticRetry(AircraftReserveCommand cmd) {
        String reg = cmd.aircraftRegistration().toUpperCase().trim();

        if (!cmd.arrivalTimeUtc().isAfter(cmd.departureTimeUtc())) {
            return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                    "INVALID_TIME_WINDOW", "Arrival time must be after departure time.");
        }

        for (int attempt = 1; attempt <= MAX_CONCURRENCY_RETRIES; attempt++) {
            AircraftAggregate agg;
            try {
                agg = eventStoreService.loadAggregate(reg);
            } catch (AircraftNotFoundException ex) {
                return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                        "AIRCRAFT_NOT_FOUND", "Aircraft " + reg + " does not exist.");
            }

            // Idempotência ao nível da Saga (mesmo com messageId novo após reenvio da DLQ)
            boolean alreadyReserved = agg.getActiveReservations().stream()
                    .anyMatch(r -> cmd.sagaId().equals(r.getSagaId()));
            if (alreadyReserved) {
                return AircraftSagaReply.approved(cmd.sagaId(), cmd.messageId(), reg);
            }

            if (!isAirworthyStatus(agg.getStatus())) {
                return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                        "AIRCRAFT_NOT_AIRWORTHY", "Aircraft status is " + agg.getStatus() + ".");
            }

            if (hasMaintenanceConflict(agg, cmd.departureTimeUtc(), cmd.arrivalTimeUtc())) {
                return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                        "MAINTENANCE_CONFLICT", "Aircraft has maintenance scheduled during the flight window.");
            }

            if (hasTurnaroundOrOverlapConflict(agg, cmd.departureTimeUtc(), cmd.arrivalTimeUtc())) {
                return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                        "TURNAROUND_CONFLICT", "Minimum turnaround of " + minTurnaroundMinutes + " minutes violated or overlapping flight.");
            }

            try {
                Map<String, Object> payload = new HashMap<>();
                payload.put("sagaId", cmd.sagaId());
                payload.put("flightReference", cmd.flightReference());
                payload.put("departureTimeUtc", cmd.departureTimeUtc().toString());
                payload.put("arrivalTimeUtc", cmd.arrivalTimeUtc().toString());

                eventStoreService.appendEvent(reg, agg.getVersion(), AircraftEventType.AIRCRAFT_RESERVED, payload, cmd.sagaId());
                LOG.info("Aeronave {} reservada com sucesso para voo {} (janela {} -> {})",
                        reg, cmd.flightReference(), cmd.departureTimeUtc(), cmd.arrivalTimeUtc());
                return AircraftSagaReply.approved(cmd.sagaId(), cmd.messageId(), reg);
            } catch (ConcurrencyConflictException ex) {
                LOG.warn("Conflito de concorrência otimista na aeronave {} (tentativa {}/{}). A recarregar estado.",
                        reg, attempt, MAX_CONCURRENCY_RETRIES);
            }
        }

        return AircraftSagaReply.rejected(cmd.sagaId(), cmd.messageId(), reg,
                "CONCURRENCY_CONFLICT", "Concurrent reservation conflict on aircraft " + reg + ".");
    }

    private void executeReleaseWithOptimisticRetry(String sagaId, String reg) {
        for (int attempt = 1; attempt <= MAX_CONCURRENCY_RETRIES; attempt++) {
            AircraftAggregate agg;
            try {
                agg = eventStoreService.loadAggregate(reg);
            } catch (AircraftNotFoundException ex) {
                return;
            }

            boolean hasReservation = agg.getActiveReservations().stream()
                    .anyMatch(r -> sagaId.equals(r.getSagaId()));
            if (!hasReservation) {
                return;
            }

            try {
                eventStoreService.appendEvent(
                        reg, agg.getVersion(), AircraftEventType.RESERVATION_RELEASED,
                        Map.of("sagaId", sagaId), sagaId);
                LOG.info("Reserva libertada (compensação C3) na aeronave {} para saga {}", reg, sagaId);
                return;
            } catch (ConcurrencyConflictException ex) {
                LOG.warn("Conflito ao compensar aeronave {} (tentativa {}/{}).", reg, attempt, MAX_CONCURRENCY_RETRIES);
            }
        }
    }

    private boolean isAirworthyStatus(String status) {
        return "ACTIVE".equalsIgnoreCase(status) || "OPERATIONAL".equalsIgnoreCase(status);
    }

    private boolean hasMaintenanceConflict(AircraftAggregate agg, Instant dep, Instant arr) {
        return agg.getScheduledMaintenances().stream()
                .anyMatch(m -> dep.isBefore(m.getEndUtc()) && arr.isAfter(m.getStartUtc()));
    }

    private boolean hasTurnaroundOrOverlapConflict(AircraftAggregate agg, Instant dep, Instant arr) {
        Duration turnaround = Duration.ofMinutes(minTurnaroundMinutes);
        return agg.getActiveReservations().stream().anyMatch(existing -> {
            Instant blockedFrom = existing.getDepartureTimeUtc().minus(turnaround);
            Instant blockedUntil = existing.getArrivalTimeUtc().plus(turnaround);
            return dep.isBefore(blockedUntil) && arr.isAfter(blockedFrom);
        });
    }

    private void saveProcessed(String messageId, String sagaId, String step, AircraftSagaReply reply) {
        String json = objectMapper.writeValueAsString(reply);
        processedRepository.save(new ProcessedSagaMessage(messageId, sagaId, step, json, Instant.now()));
    }

    private void sendReply(AircraftSagaReply reply) {
        rabbitTemplate.convertAndSend(RabbitMQConfig.SAGA_EXCHANGE, RabbitMQConfig.SFO_T3_REPLY_KEY, reply);
    }
}
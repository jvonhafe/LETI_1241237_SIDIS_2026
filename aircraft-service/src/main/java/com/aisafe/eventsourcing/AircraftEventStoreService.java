package com.aisafe.eventsourcing;

import com.aisafe.core.exception.AircraftNotFoundException;
import com.aisafe.cqrs.event.AircraftEvent;
import com.aisafe.cqrs.event.AircraftEventPublisher;
import com.aisafe.cqrs.query.AircraftReadModel;
import com.aisafe.cqrs.query.AircraftReadModelRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AircraftEventStoreService {

    private static final Logger LOG = LoggerFactory.getLogger(AircraftEventStoreService.class);
    private static final int CURRENT_SCHEMA_VERSION = 1;

    private final AircraftEventStoreRepository eventRepository;
    private final AircraftSnapshotRepository snapshotRepository;
    private final AircraftReadModelRepository readModelRepository;
    private final AircraftEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final int snapshotInterval;

    public AircraftEventStoreService(AircraftEventStoreRepository eventRepository,
                                     AircraftSnapshotRepository snapshotRepository,
                                     AircraftReadModelRepository readModelRepository,
                                     AircraftEventPublisher eventPublisher,
                                     ObjectMapper objectMapper,
                                     @Value("${aisafe.eventsourcing.snapshot-interval:8}") int snapshotInterval) {
        this.eventRepository = eventRepository;
        this.snapshotRepository = snapshotRepository;
        this.readModelRepository = readModelRepository;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
        this.snapshotInterval = snapshotInterval;
    }

    public boolean exists(String registration) {
        return eventRepository.existsByAggregateId(registration);
    }

    @Transactional
    public AircraftAggregate appendEvent(String aggregateId, long expectedVersion, String eventType,
                                         Map<String, Object> payloadMap, String sagaId) {
        long nextVersion = expectedVersion + 1;
        String payloadJson = objectMapper.writeValueAsString(payloadMap);
        String principal = resolvePrincipal();

        AircraftStoredEvent stored = new AircraftStoredEvent(
                aggregateId, nextVersion, eventType, CURRENT_SCHEMA_VERSION,
                payloadJson, Instant.now(), principal, sagaId
        );

        try {
            eventRepository.saveAndFlush(stored);
        } catch (DataIntegrityViolationException ex) {
            throw new ConcurrencyConflictException(aggregateId, expectedVersion);
        }

        AircraftAggregate aggregate = loadAggregate(aggregateId);

        if (snapshotInterval > 0 && nextVersion % snapshotInterval == 0) {
            String stateJson = objectMapper.writeValueAsString(aggregate);
            snapshotRepository.save(new AircraftSnapshot(aggregateId, nextVersion, stateJson, Instant.now()));
            LOG.info("Snapshot gravado para aeronave {} na versão {}", aggregateId, nextVersion);
        }

        updateReadModelProjection(aggregate);
        publishToBrokerQuietly(aggregate, eventType);
        return aggregate;
    }

    @Transactional(readOnly = true)
    public AircraftAggregate loadAggregate(String aggregateId) {
        Optional<AircraftSnapshot> latestSnap = snapshotRepository.findTopByAggregateIdOrderByVersionDesc(aggregateId);
        AircraftAggregate aggregate;
        List<AircraftStoredEvent> events;

        if (latestSnap.isPresent()) {
            aggregate = objectMapper.readValue(latestSnap.get().getStateJson(), AircraftAggregate.class);
            events = eventRepository.findByAggregateIdAndVersionGreaterThanOrderByVersionAsc(
                    aggregateId, latestSnap.get().getVersion());
        } else {
            aggregate = new AircraftAggregate();
            events = eventRepository.findByAggregateIdOrderByVersionAsc(aggregateId);
            if (events.isEmpty()) {
                throw new AircraftNotFoundException(aggregateId);
            }
        }

        for (AircraftStoredEvent e : events) {
            aggregate.apply(e, objectMapper);
        }
        return aggregate;
    }

    @Transactional(readOnly = true)
    public AircraftAggregate loadAggregateAt(String aggregateId, Instant at) {
        List<AircraftStoredEvent> events =
                eventRepository.findByAggregateIdAndOccurredAtLessThanEqualOrderByVersionAsc(aggregateId, at);
        if (events.isEmpty()) {
            throw new AircraftNotFoundException(aggregateId);
        }
        AircraftAggregate aggregate = new AircraftAggregate();
        for (AircraftStoredEvent e : events) {
            aggregate.apply(e, objectMapper);
        }
        return aggregate;
    }

    @Transactional(readOnly = true)
    public List<AircraftStoredEvent> getEventHistory(String aggregateId) {
        List<AircraftStoredEvent> events = eventRepository.findByAggregateIdOrderByVersionAsc(aggregateId);
        if (events.isEmpty()) {
            throw new AircraftNotFoundException(aggregateId);
        }
        return events;
    }

    @Transactional
    public int rebuildAllProjections() {
        readModelRepository.deleteAll();
        List<String> aggregateIds = eventRepository.findAllAggregateIds();
        for (String id : aggregateIds) {
            List<AircraftStoredEvent> allEvents = eventRepository.findByAggregateIdOrderByVersionAsc(id);
            AircraftAggregate agg = new AircraftAggregate();
            for (AircraftStoredEvent e : allEvents) {
                agg.apply(e, objectMapper);
            }
            updateReadModelProjection(agg);
        }
        LOG.info("Projeção CQRS reconstruída de raiz para {} aeronaves.", aggregateIds.size());
        return aggregateIds.size();
    }

    private void updateReadModelProjection(AircraftAggregate agg) {
        if (agg.getRegistration() == null) return;
        readModelRepository.save(new AircraftReadModel(
                agg.getRegistration(),
                agg.getModelId(),
                agg.getManufacturingDate(),
                agg.getStatus()
        ));
    }

    private void publishToBrokerQuietly(AircraftAggregate agg, String eventType) {
        try {
            String legacyType = AircraftEventType.AIRCRAFT_REGISTERED.equals(eventType) ? "CREATED" : "UPDATED";
            eventPublisher.publish(new AircraftEvent(
                    legacyType, agg.getRegistration(), agg.getModelId(),
                    agg.getManufacturingDate(), agg.getStatus()
            ));
        } catch (Exception ex) {
            LOG.warn("Não foi possível publicar evento CQRS no RabbitMQ para {}: {}", agg.getRegistration(), ex.getMessage());
        }
    }

    private static String resolvePrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return "system";
        }
        if (auth.getPrincipal() instanceof Jwt jwt) {
            String preferred = jwt.getClaimAsString("preferred_username");
            if (preferred != null && !preferred.isBlank()) {
                return preferred;
            }
            if (jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
                return jwt.getSubject();
            }
        }
        return auth.getName() != null ? auth.getName() : "system";
    }
}
package com.aisafe.eventsourcing;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
public class AircraftAggregate {

    private String registration;
    private String modelId;
    private LocalDate manufacturingDate;
    private String status;
    private long version = 0;
    private Instant lastModifiedAt;
    private String lastModifiedBy;

    private List<ReservationWindow> activeReservations = new ArrayList<>();
    private List<MaintenanceWindow> scheduledMaintenances = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReservationWindow {
        private String sagaId;
        private String flightReference;
        private Instant departureTimeUtc;
        private Instant arrivalTimeUtc;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MaintenanceWindow {
        private String recordId;
        private Instant startUtc;
        private Instant endUtc;
    }

    public void apply(AircraftStoredEvent event, ObjectMapper mapper) {
        Map<String, Object> data = mapper.readValue(event.getPayload(), new TypeReference<>() {});
        data = upcastIfNeeded(event.getEventType(), event.getSchemaVersion(), data);

        switch (event.getEventType()) {
            case AircraftEventType.AIRCRAFT_REGISTERED -> {
                this.registration = event.getAggregateId();
                this.modelId = asString(data.get("modelId"));
                String mfg = asString(data.get("manufacturingDate"));
                this.manufacturingDate = mfg != null ? LocalDate.parse(mfg) : null;
                this.status = asString(data.get("status"));
            }
            case AircraftEventType.AIRCRAFT_RESERVED -> {
                String sagaId = asString(data.get("sagaId"));
                this.activeReservations.removeIf(r -> r.getSagaId().equals(sagaId));
                this.activeReservations.add(new ReservationWindow(
                        sagaId,
                        asString(data.get("flightReference")),
                        Instant.parse(asString(data.get("departureTimeUtc"))),
                        Instant.parse(asString(data.get("arrivalTimeUtc")))
                ));
            }
            case AircraftEventType.RESERVATION_RELEASED -> {
                String sagaId = asString(data.get("sagaId"));
                this.activeReservations.removeIf(r -> r.getSagaId().equals(sagaId));
            }
            case AircraftEventType.MAINTENANCE_RECORDED -> {
                String recordId = asString(data.get("recordId"));
                String start = asString(data.get("startUtc"));
                String end = asString(data.get("endUtc"));
                if (start != null && end != null) {
                    this.scheduledMaintenances.removeIf(m -> m.getRecordId().equals(recordId));
                    this.scheduledMaintenances.add(new MaintenanceWindow(
                            recordId, Instant.parse(start), Instant.parse(end)));
                }
                String newStatus = asString(data.get("status"));
                if (newStatus != null) {
                    this.status = newStatus;
                }
            }
            case AircraftEventType.AIRCRAFT_GROUNDED -> this.status = "GROUNDED";
            case AircraftEventType.AIRCRAFT_RETURNED_TO_SERVICE -> {
                String recordId = asString(data.get("recordId"));
                if (recordId != null) {
                    this.scheduledMaintenances.removeIf(m -> m.getRecordId().equals(recordId));
                }
                this.status = "ACTIVE";
            }
            case AircraftEventType.AIRCRAFT_STATUS_CHANGED -> {
                String newStatus = asString(data.get("status"));
                if (newStatus != null) {
                    this.status = newStatus;
                }
            }
            default -> { /* Ignora tipos desconhecidos para compatibilidade futura */ }
        }

        this.version = event.getVersion();
        this.lastModifiedAt = event.getOccurredAt();
        this.lastModifiedBy = event.getPrincipal();
    }

    /** Hook de upcasting para evoluções futuras do esquema de eventos (ex.: v1 -> v2). */
    private Map<String, Object> upcastIfNeeded(String eventType, int schemaVersion, Map<String, Object> data) {
        return data;
    }

    private static String asString(Object v) {
        return v == null ? null : v.toString();
    }
}
package com.aisafe.service;

import com.aisafe.core.exception.ResourceNotFoundException;
import com.aisafe.cqrs.event.AircraftEventPublisher;
import com.aisafe.cqrs.event.MaintenanceEvent;
import com.aisafe.cqrs.query.AircraftReadModel;
import com.aisafe.cqrs.query.AircraftReadModelRepository;
import com.aisafe.cqrs.query.MaintenanceReadModel;
import com.aisafe.cqrs.query.MaintenanceReadModelRepository;
import com.aisafe.model.AircraftRegistration;
import com.aisafe.model.MaintenanceRecord;
import com.aisafe.model.MaintenanceTemplate;
import com.aisafe.repository.MaintenanceRecordRepository;
import com.aisafe.repository.MaintenanceTemplateRepository;
import org.springframework.stereotype.Service;
import com.aisafe.eventsourcing.AircraftAggregate;
import com.aisafe.eventsourcing.AircraftEventStoreService;
import com.aisafe.eventsourcing.AircraftEventType;

import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;

@Service
public class MaintenanceService {

    private final MaintenanceRecordRepository recordRepository;
    private final MaintenanceTemplateRepository templateRepository;
    private final AircraftEventStoreService eventStoreService;
    private final AircraftReadModelRepository aircraftReadRepository;
    private final MaintenanceReadModelRepository maintenanceReadRepository;
    private final AircraftEventPublisher eventPublisher;

    public MaintenanceService(
            MaintenanceRecordRepository recordRepository,
            MaintenanceTemplateRepository templateRepository,
            AircraftEventStoreService eventStoreService,
            AircraftReadModelRepository aircraftReadRepository,
            MaintenanceReadModelRepository maintenanceReadRepository,
            AircraftEventPublisher eventPublisher
    ) {
        this.recordRepository = recordRepository;
        this.templateRepository = templateRepository;
        this.eventStoreService = eventStoreService;
        this.aircraftReadRepository = aircraftReadRepository;
        this.maintenanceReadRepository = maintenanceReadRepository;
        this.eventPublisher = eventPublisher;
    }

    public MaintenanceTemplate createTemplate(MaintenanceTemplate template) {
        return templateRepository.save(template);
    }

    public MaintenanceRecord createRecord(MaintenanceRecord record) {
        String reg = record.getAircraftRegistration();
        AircraftRegistration registration = new AircraftRegistration(reg);

        String normalizedReg = registration.getRegistration();
        if (!eventStoreService.exists(normalizedReg)) {
            throw new ResourceNotFoundException("Aircraft not found");
        }

        String templateIdStr = record.getTemplateId() != null ? String.valueOf(record.getTemplateId()) : null;
        MaintenanceTemplate template = templateRepository.findById(templateIdStr)
                .orElseThrow(() -> new ResourceNotFoundException("Maintenance template not found"));

        if (record.getChecklist() == null || record.getChecklist().isEmpty()) {
            if (template.getChecklist() != null) {
                record.setChecklist(new ArrayList<>(template.getChecklist()));
            }
        }

        MaintenanceRecord saved = recordRepository.save(record);

        AircraftAggregate current = eventStoreService.loadAggregate(normalizedReg);
        Map<String, Object> payload = new HashMap<>();
        payload.put("recordId", saved.getId());
        payload.put("status", "UNDER_MAINTENANCE");
        if (saved.getPeriod() != null) {
            payload.put("startUtc", saved.getPeriod().getStartDate().toInstant(ZoneOffset.UTC).toString());
            payload.put("endUtc", saved.getPeriod().getEndDate().toInstant(ZoneOffset.UTC).toString());
        }
        eventStoreService.appendEvent(normalizedReg, current.getVersion(), AircraftEventType.MAINTENANCE_RECORDED, payload, null);

        eventPublisher.publishMaintenance(new MaintenanceEvent(
                "CREATED",
                saved.getId(),
                saved.getAircraftRegistration(),
                saved.getTemplateId(),
                saved.getExpectedDurationHours(),
                saved.getStatus(),
                saved.getCompletionNotes(),
                saved.getComponent() != null ? saved.getComponent().name() : null,
                saved.getCost()
        ));

        return saved;
    }

    public List<MaintenanceReadModel> recordsForAircraft(String registration) {
        if (!aircraftReadRepository.existsById(registration)) {
            throw new ResourceNotFoundException("Aircraft not found");
        }
        return maintenanceReadRepository.findByAircraftRegistration(registration);
    }

    public Double totalHoursForAircraft(String registration) {
        if (!aircraftReadRepository.existsById(registration)) {
            throw new ResourceNotFoundException("Aircraft not found");
        }
        return maintenanceReadRepository.totalMaintenanceHoursByAircraft(registration);
    }

    public Double totalHoursForFleet() {
        return maintenanceReadRepository.totalMaintenanceHoursForFleet();
    }

    public MaintenanceRecord completeRecord(String recordId, String completionNotes) {
        MaintenanceRecord record = recordRepository.findById(recordId)
                .orElseThrow(() -> new ResourceNotFoundException("Maintenance record not found"));

        record.complete(completionNotes);

        String reg = record.getAircraftRegistration();
        AircraftRegistration registration = new AircraftRegistration(reg);

        String normalizedReg = registration.getRegistration();
        if (!eventStoreService.exists(normalizedReg)) {
            throw new ResourceNotFoundException("Aircraft not found");
        }

        MaintenanceRecord saved = recordRepository.save(record);

        AircraftAggregate current = eventStoreService.loadAggregate(normalizedReg);
        eventStoreService.appendEvent(
                normalizedReg, current.getVersion(), AircraftEventType.AIRCRAFT_RETURNED_TO_SERVICE,
                Map.of("recordId", saved.getId(), "status", "ACTIVE"), null);

        eventPublisher.publishMaintenance(new MaintenanceEvent(
                "COMPLETED",
                saved.getId(),
                saved.getAircraftRegistration(),
                saved.getTemplateId(),
                saved.getExpectedDurationHours(),
                saved.getStatus(),
                saved.getCompletionNotes(),
                saved.getComponent() != null ? saved.getComponent().name() : null,
                saved.getCost()
        ));

        return saved;
    }
}
package com.aisafe.application.usecase;

import com.aisafe.core.exception.DuplicateAircraftRegistrationException;
import com.aisafe.core.exception.ResourceNotFoundException;
import com.aisafe.cqrs.query.AircraftModelReadModelRepository;
import com.aisafe.eventsourcing.AircraftAggregate;
import com.aisafe.eventsourcing.AircraftEventStoreService;
import com.aisafe.eventsourcing.AircraftEventType;
import com.aisafe.model.Aircraft;
import com.aisafe.model.AircraftRegistration;
import com.aisafe.repository.AircraftModelRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

@Service
public class RegisterAircraftUseCase {

    private final AircraftEventStoreService eventStoreService;
    private final AircraftModelRepository modelRepository;
    private final AircraftModelReadModelRepository modelReadRepository;

    public RegisterAircraftUseCase(AircraftEventStoreService eventStoreService,
                                   AircraftModelRepository modelRepository,
                                   AircraftModelReadModelRepository modelReadRepository) {
        this.eventStoreService = eventStoreService;
        this.modelRepository = modelRepository;
        this.modelReadRepository = modelReadRepository;
    }

    public Aircraft execute(String registrationNumber, String modelId, LocalDate manufacturingDate, String status) {
        AircraftRegistration registration = new AircraftRegistration(registrationNumber);
        String reg = registration.getRegistration();

        if (eventStoreService.exists(reg)) {
            throw new DuplicateAircraftRegistrationException(reg);
        }

        if (!modelRepository.existsById(modelId) && !modelReadRepository.existsById(modelId)) {
            throw new ResourceNotFoundException("Modelo de aeronave não encontrado.");
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("modelId", modelId);
        payload.put("manufacturingDate", manufacturingDate != null ? manufacturingDate.toString() : null);
        payload.put("status", status != null ? status.toUpperCase() : "ACTIVE");

        AircraftAggregate agg = eventStoreService.appendEvent(
                reg, 0L, AircraftEventType.AIRCRAFT_REGISTERED, payload, null);

        Aircraft result = new Aircraft();
        result.setRegistrationNumber(registration);
        result.setModelId(agg.getModelId());
        result.setManufacturingDate(agg.getManufacturingDate());
        result.setStatus(agg.getStatus());
        result.setVersion(agg.getVersion());
        return result;
    }
}
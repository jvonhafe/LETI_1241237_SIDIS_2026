package com.aisafe.cqrs.query;

import com.aisafe.eventsourcing.AircraftEventStoreService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class ReadModelInitializer implements CommandLineRunner {

    private final AircraftEventStoreService eventStoreService;

    public ReadModelInitializer(AircraftEventStoreService eventStoreService) {
        this.eventStoreService=eventStoreService;
    }

    @Override
    public void run(String... args) {
        eventStoreService.rebuildAllProjections();
    }
}
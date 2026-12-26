package com.aisafe.config;

import com.aisafe.application.usecase.SfoT2UseCase;
import com.aisafe.messaging.saga.ReserveRouteAndSlotCommand;
import com.aisafe.model.IataCode;
import com.aisafe.readmodel.AirportReadRepository;
import com.aisafe.readmodel.RouteReadRepository;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteHistoryRepository;
import com.aisafe.repository.RouteRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** O seed não duplica dados e permite demonstrar todos os resultados do passo T2. */
@SpringBootTest(properties = "aisafe.demo-seed.enabled=true")
@ActiveProfiles("test")
class DemoDataSeederTest {

    @Autowired
    private DemoDataSeeder seeder;
    @Autowired
    private SfoT2UseCase sfoT2UseCase;
    @Autowired
    private AirportRepository airports;
    @Autowired
    private RouteRepository routes;
    @Autowired
    private RouteHistoryRepository history;
    @Autowired
    private AirportReadRepository airportReadModels;
    @Autowired
    private RouteReadRepository routeReadModels;

    @Test
    void correrDeNovoNaoDuplicaNemRepoeValoresAlterados() {
        var faro = airports.findById(new IataCode("FAO")).orElseThrow();
        faro.updateStatus("UNDER_MAINTENANCE");
        airports.save(faro);

        seeder.run(null);

        assertEquals(List.of(5L, 5L, 5L, 5L, 5L), List.of(airports.count(), routes.count(), history.count(),
                airportReadModels.count(), routeReadModels.count()));
        faro = airports.findById(new IataCode("FAO")).orElseThrow();
        assertEquals("UNDER_MAINTENANCE", faro.getStatus());
        faro.updateStatus("OPERATIONAL");
        airports.save(faro);
    }

    @Test
    void cadaRotaDemonstraUmResultadoDeT2() {
        assertEquals("APPROVED", reserve("OPO", "LIS", "2026-12-29T14:30:00Z"));
        assertEquals("NIGHT_CURFEW_VIOLATION", reserve("OPO", "LIS", "2026-12-29T23:30:00Z"));
        assertEquals("AIRPORT_NOT_CERTIFIED", reserve("LIS", "FAO", "2026-12-29T14:30:00Z"));
        assertEquals("AIRPORT_NOT_OPERATIONAL", reserve("LIS", "PDL", "2026-12-29T14:30:00Z"));
        assertEquals("ROUTE_INACTIVE", reserve("OPO", "FNC", "2026-12-29T14:30:00Z"));

        assertEquals("APPROVED", reserve("FNC", "LIS", "2026-12-29T14:10:00Z"));
        assertEquals("APPROVED", reserve("FNC", "LIS", "2026-12-29T14:20:00Z"));
        assertEquals("SLOT_UNAVAILABLE", reserve("FNC", "LIS", "2026-12-29T14:30:00Z"));
    }

    private String reserve(String origin, String destination, String departure) {
        Long routeId = routeReadModels.findByOriginIataAndDestinationIata(origin, destination).get(0).getId();
        var reply = sfoT2UseCase.reserveRouteAndSlot(new ReserveRouteAndSlotCommand(UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), "TP1", routeId, "CAT_II", Instant.parse(departure))).orElseThrow();
        return reply.reasonCode() == null ? reply.status() : reply.reasonCode();
    }
}

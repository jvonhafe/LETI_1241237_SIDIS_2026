package com.aisafe.config;

import com.aisafe.application.usecase.RouteUseCaseHelper;
import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.model.RouteStatus;
import com.aisafe.readmodel.AirportReadModel;
import com.aisafe.readmodel.AirportReadRepository;
import com.aisafe.readmodel.RouteReadModel;
import com.aisafe.readmodel.RouteReadRepository;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalTime;

/**
 * Dados para demonstrar cada resultado do passo T2 (aeronave CAT_II):
 * <ul>
 *   <li>OPO-LIS: APPROVED de dia; NIGHT_CURFEW_VIOLATION entre as 23:00 e as 06:00 (R0)</li>
 *   <li>FNC-LIS: SLOT_UNAVAILABLE ao 3.º voo na mesma hora (capacidade 2)</li>
 *   <li>LIS-FAO: AIRPORT_NOT_CERTIFIED (Faro é CAT_I)</li>
 *   <li>LIS-PDL: AIRPORT_NOT_OPERATIONAL (Ponta Delgada está CLOSED)</li>
 *   <li>OPO-FNC: ROUTE_INACTIVE</li>
 * </ul>
 * Só insere o que falta. Escreve também os read models, porque os GET leem deles e o seed não publica eventos.
 */
@Component
@ConditionalOnProperty(name = "aisafe.demo-seed.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final AirportRepository airports;
    private final RouteRepository routes;
    private final AirportReadRepository airportReadModels;
    private final RouteReadRepository routeReadModels;
    private final RouteUseCaseHelper helper;
    private final TransactionTemplate transaction;

    public DemoDataSeeder(AirportRepository airports, RouteRepository routes,
                          AirportReadRepository airportReadModels, RouteReadRepository routeReadModels,
                          RouteUseCaseHelper helper, TransactionTemplate transaction) {
        this.airports = airports;
        this.routes = routes;
        this.airportReadModels = airportReadModels;
        this.routeReadModels = routeReadModels;
        this.helper = helper;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            transaction.executeWithoutResult(status -> seed());
        } catch (DataIntegrityViolationException e) {
            // Outra réplica arrancou ao mesmo tempo e inseriu os dados primeiro
            log.info("Seed ignorado: os dados foram inseridos por outra réplica.");
        }
    }

    private void seed() {
        LocalTime curfewStart = LocalTime.of(23, 0);
        LocalTime curfewEnd = LocalTime.of(6, 0);
        airport("OPO", "Francisco Sá Carneiro", "Porto", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 10, curfewStart, curfewEnd);
        airport("LIS", "Humberto Delgado", "Lisboa", "Europe/Lisbon", "OPERATIONAL", "CAT_III", 10, null, null);
        airport("FNC", "Cristiano Ronaldo", "Funchal", "Atlantic/Madeira", "OPERATIONAL", "CAT_II", 2, null, null);
        airport("FAO", "Gago Coutinho", "Faro", "Europe/Lisbon", "OPERATIONAL", "CAT_I", 10, null, null);
        airport("PDL", "João Paulo II", "Ponta Delgada", "Atlantic/Azores", "CLOSED", "CAT_II", 10, null, null);

        // Serializa réplicas concorrentes: a tabela de rotas não tem chave única por origem/destino
        airports.findByIataCodeForUpdate(new IataCode("OPO"));
        route("OPO", "LIS", 55, 277.0, RouteStatus.ACTIVE);
        route("FNC", "LIS", 100, 965.0, RouteStatus.ACTIVE);
        route("LIS", "FAO", 45, 218.0, RouteStatus.ACTIVE);
        route("LIS", "PDL", 145, 1450.0, RouteStatus.ACTIVE);
        route("OPO", "FNC", 120, 1230.0, RouteStatus.DEACTIVATED);
    }

    private void airport(String iata, String name, String city, String timezone, String status,
                         String certification, int slotsPerHour, LocalTime curfewStart, LocalTime curfewEnd) {
        IataCode code = new IataCode(iata);
        if (airports.existsById(code)) {
            return;
        }
        Airport airport = new Airport(code, name, city, "Portugal", timezone, status);
        airport.updateOperationalConstraints(certification, slotsPerHour, curfewStart, curfewEnd);
        airports.saveAndFlush(airport);

        AirportReadModel readModel = airportReadModels.findById(iata).orElseGet(AirportReadModel::new);
        readModel.setIataCode(iata);
        readModel.setName(name);
        readModel.setCity(city);
        readModel.setCountry("Portugal");
        readModel.setTimezone(timezone);
        readModel.setStatus(status);
        airportReadModels.save(readModel);
        log.info("Seed: aeroporto {} criado.", iata);
    }

    private void route(String originIata, String destinationIata, int minutes, double distanceKm, RouteStatus status) {
        Airport origin = helper.getAirport(originIata);
        Airport destination = helper.getAirport(destinationIata);
        if (!routes.findByOriginAirportAndDestinationAirport(origin, destination).isEmpty()) {
            return;
        }
        Route route = new Route();
        route.setOriginAirport(origin);
        route.setDestinationAirport(destination);
        route.setEstimatedFlightTimeMinutes(minutes);
        route.setMinimumRange((int) (distanceKm * 1.5));
        route.setMinimumCapacity(100);
        route.setDistanceKm(distanceKm);
        route.setStatus(status);
        Route saved = routes.save(route);
        helper.saveHistory(saved, "CREATED", "Route created by demo seed.");

        RouteReadModel readModel = new RouteReadModel();
        readModel.setId(saved.getId());
        readModel.setOriginIata(originIata);
        readModel.setOriginName(origin.getName());
        readModel.setDestinationIata(destinationIata);
        readModel.setDestinationName(destination.getName());
        readModel.setEstimatedFlightTimeMinutes(minutes);
        readModel.setMinimumRange(saved.getMinimumRange());
        readModel.setMinimumCapacity(saved.getMinimumCapacity());
        readModel.setDistanceKm(distanceKm);
        readModel.setStatus(status.name());
        routeReadModels.save(readModel);
        log.info("Seed: rota {}-{} criada com o id {} ({}).", originIata, destinationIata, saved.getId(), status);
    }
}

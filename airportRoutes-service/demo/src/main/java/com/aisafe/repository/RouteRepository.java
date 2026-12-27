package com.aisafe.repository;

import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.model.RouteStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RouteRepository extends JpaRepository<Route, Long> {

    @Query("SELECT r FROM Route r WHERE r.originAirport.iataCode = :airport OR r.destinationAirport.iataCode = :airport")
    List<Route> findRoutesByAirport(@Param("airport") IataCode airport);

    List<Route> findByOriginAirport(Airport originAirport);

    List<Route> findByDestinationAirport(Airport destinationAirport);

    List<Route> findByOriginAirportAndDestinationAirport(Airport originAirport, Airport destinationAirport);


    @Query("SELECT r FROM Route r WHERE r.originAirport.iataCode.code = :origin AND r.destinationAirport.iataCode.code = :destination ORDER BY r.id")
    List<Route> findByIataCodes(@Param("origin") String origin, @Param("destination") String destination);

    boolean existsByOriginAirportAndDestinationAirportAndStatus(
            Airport originAirport,
            Airport destinationAirport,
            RouteStatus status
    );
}
package com.aisafe.grpc;

import com.aisafe.model.Airport;
import com.aisafe.model.IataCode;
import com.aisafe.model.Route;
import com.aisafe.repository.AirportRepository;
import com.aisafe.repository.RouteRepository;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;

/** Chamadas gRPC reais (Netty em porta efémera) com tokens assinados e dados em H2. */
@SpringBootTest(properties = {"spring.grpc.server.enabled=true", "spring.grpc.server.port=0"})
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AirportRoutesGrpcTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static FakeKeycloak keycloak;

    @Autowired
    private GrpcServerLifecycle server;
    @Autowired
    private AirportRepository airports;
    @Autowired
    private RouteRepository routes;
    @Autowired
    private ObservationRegistry observations;
    @Autowired
    private PrometheusMeterRegistry prometheus;
    @MockitoSpyBean
    private JwtDecoder jwtDecoder;

    private ManagedChannel channel;
    private Route route;

    @DynamicPropertySource
    static void keycloak(DynamicPropertyRegistry registry) throws Exception {
        keycloak = new FakeKeycloak();
        keycloak.register(registry);
    }

    @AfterAll
    static void stopKeycloak() {
        keycloak.close();
    }

    @BeforeEach
    void setUp() {
        Airport opo = new Airport(new IataCode("OPO"), "Sá Carneiro", "Porto", "Portugal", "Europe/Lisbon", "OPERATIONAL");
        opo.updateOperationalConstraints("CAT_III", 12, LocalTime.of(23, 0), LocalTime.of(6, 0));
        opo = airports.save(opo);
        // Aeroporto só com o mínimo: sem timezone nem curfew
        Airport lis = airports.save(new Airport(new IataCode("LIS"), null, null, null, null, "CLOSED"));
        route = saveRoute(opo, lis, 277.5, 55);
        channel = ManagedChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
    }

    @AfterEach
    void tearDown() {
        channel.shutdownNow();
    }

    private Route saveRoute(Airport origin, Airport destination, Double distanceKm, Integer minutes) {
        Route r = new Route();
        r.setOriginAirport(origin);
        r.setDestinationAirport(destination);
        r.setDistanceKm(distanceKm);
        r.setEstimatedFlightTimeMinutes(minutes);
        return routes.save(r);
    }

    private AirportRoutesGrpcServiceGrpc.AirportRoutesGrpcServiceBlockingStub stub(String authorization) {
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("traceparent", Metadata.ASCII_STRING_MARSHALLER),
                "00-" + TRACE_ID + "-00f067aa0ba902b7-01");
        if (authorization != null) {
            headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), authorization);
        }
        return AirportRoutesGrpcServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    private AirportRoutesGrpcServiceGrpc.AirportRoutesGrpcServiceBlockingStub as(String role) throws Exception {
        return stub("Bearer " + keycloak.token(role));
    }

    private static RouteRequest routeId(long id) {
        return RouteRequest.newBuilder().setRouteId(id).build();
    }

    private static AirportRequest iata(String code) {
        return AirportRequest.newBuilder().setIataCode(code).build();
    }

    private static Status.Code codeOf(Runnable call) {
        try {
            call.run();
            return Status.Code.OK;
        } catch (StatusRuntimeException e) {
            return e.getStatus().getCode();
        }
    }

    @Test
    void getRouteDetailsDevolveARota() throws Exception {
        assertEquals(RouteDetailsResponse.newBuilder()
                .setRouteId(route.getId()).setOriginIata("OPO").setDestinationIata("LIS").setStatus("ACTIVE")
                .setDistanceKm(277.5).setEstimatedFlightTimeMinutes(55)
                .setOriginCertificationCategory("CAT_III").setDestinationCertificationCategory("CAT_II")
                .build(), as("FLIGHT_PLANNER").getRouteDetails(routeId(route.getId())));
    }

    @Test
    void checkAirportOperationalDevolveOAeroporto() throws Exception {
        assertEquals(AirportStatusResponse.newBuilder()
                .setIataCode("OPO").setStatus("OPERATIONAL").setTimezone("Europe/Lisbon")
                .setCertificationCategory("CAT_III").setHourlySlotCapacity(12)
                .setCurfewStartLocal("23:00").setCurfewEndLocal("06:00")
                .build(), as("SERVICE").checkAirportOperational(iata("opo")));
    }

    @Test
    void valoresNulosNaBdSeguemComoValoresPorOmissao() throws Exception {
        AirportStatusResponse airport = as("ADMIN").checkAirportOperational(iata("LIS"));
        assertEquals("CLOSED", airport.getStatus());
        assertEquals("", airport.getTimezone());
        assertEquals("", airport.getCurfewStartLocal());
        assertEquals("", airport.getCurfewEndLocal());

        Route incomplete = saveRoute(route.getOriginAirport(), route.getDestinationAirport(), null, null);
        RouteDetailsResponse details = as("ADMIN").getRouteDetails(routeId(incomplete.getId()));
        assertEquals(0, details.getDistanceKm());
        assertEquals(0, details.getEstimatedFlightTimeMinutes());
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void routeIdInvalido(long id) throws Exception {
        var stub = as("ADMIN");
        assertEquals(Status.Code.INVALID_ARGUMENT, codeOf(() -> stub.getRouteDetails(routeId(id))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "XX", "OPOR", "O1O"})
    void iataInvalido(String code) throws Exception {
        var stub = as("ADMIN");
        assertEquals(Status.Code.INVALID_ARGUMENT, codeOf(() -> stub.checkAirportOperational(iata(code))));
    }

    @Test
    void rotaOuAeroportoInexistente() throws Exception {
        var stub = as("ADMIN");
        assertEquals(Status.Code.NOT_FOUND, codeOf(() -> stub.getRouteDetails(routeId(999_999))));
        assertEquals(Status.Code.NOT_FOUND, codeOf(() -> stub.checkAirportOperational(iata("ZZZ"))));
    }

    @Test
    void semTokenOuTokenInvalido() throws Exception {
        String expired = keycloak.token("ADMIN", Instant.now().minusSeconds(300));
        for (String authorization : new String[]{null, "Basic YTpi", "Bearer ", "Bearer token.invalido.qualquer",
                "Bearer " + expired}) {
            assertEquals(Status.Code.UNAUTHENTICATED,
                    codeOf(() -> stub(authorization).getRouteDetails(routeId(route.getId()))), authorization);
            assertEquals(Status.Code.UNAUTHENTICATED,
                    codeOf(() -> stub(authorization).checkAirportOperational(iata("OPO"))), authorization);
        }
    }

    @Test
    void keycloakIndisponivelNaoEConfundidoComTokenInvalido() {
        doThrow(new JwtException("JWKS inacessível")).when(jwtDecoder).decode("qualquer");
        StatusRuntimeException e = assertThrows(StatusRuntimeException.class,
                () -> stub("Bearer qualquer").checkAirportOperational(iata("OPO")));
        assertEquals(Status.Code.UNAVAILABLE, e.getStatus().getCode());
        assertFalse(e.getMessage().contains("JWKS"), "não expor detalhes internos");
    }

    /** As mesmas permissões dos GET do REST (AccessRules): SERVICE só lê aeroportos. */
    @ParameterizedTest(name = "{0}: rota={1} aeroporto={2}")
    @CsvSource({
            "ADMIN,                OK,                OK",
            "FLIGHT_PLANNER,       OK,                OK",
            "AUDITOR,              OK,                OK",
            "SERVICE,              PERMISSION_DENIED, OK",
            "MAINTENANCE_ENGINEER, PERMISSION_DENIED, PERMISSION_DENIED",
            "ATCC,                 PERMISSION_DENIED, PERMISSION_DENIED",
            "offline_access,       PERMISSION_DENIED, PERMISSION_DENIED",
    })
    void permissoesPorRole(String role, Status.Code routeCode, Status.Code airportCode) throws Exception {
        var stub = as(role);
        assertEquals(routeCode, codeOf(() -> stub.getRouteDetails(routeId(route.getId()))));
        assertEquals(airportCode, codeOf(() -> stub.checkAirportOperational(iata("OPO"))));
        // Sem permissão, a resposta não revela se a rota existe
        if (routeCode == Status.Code.PERMISSION_DENIED) {
            assertEquals(routeCode, codeOf(() -> stub.getRouteDetails(routeId(999_999))));
        }
    }

    @Test
    void cadaChamadaFicaNaAuditoriaComUtilizadorETrace(CapturedOutput output) throws Exception {
        as("AUDITOR").checkAirportOperational(iata("OPO"));
        var denied = as("MAINTENANCE_ENGINEER");
        codeOf(() -> denied.getRouteDetails(routeId(1)));
        codeOf(() -> stub(null).getRouteDetails(routeId(1)));

        assertAudit(output, "actor=user-AUDITOR role=ROLE_AUDITOR method=CheckAirportOperational", "status=OK outcome=SUCCESS");
        assertAudit(output, "actor=user-MAINTENANCE_ENGINEER role=ROLE_MAINTENANCE_ENGINEER method=GetRouteDetails",
                "status=PERMISSION_DENIED outcome=DENIED");
        assertAudit(output, "actor=anonymous role=- method=GetRouteDetails", "status=UNAUTHENTICATED outcome=DENIED");
        assertFalse(output.getOut().contains("eyJ"), "o token nunca pode ir para os logs");
    }

    /** Os nomes usados nos SLI (docs/P3_SERVICE_NOTES.md) existem e têm buckets para calcular p95/p99. */
    @Test
    void latenciasDeGrpcET2TemHistograma() throws Exception {
        as("ADMIN").checkAirportOperational(iata("OPO"));
        Observation.createNotStarted("spring.rabbit.listener", observations).observe(() -> { });

        String metrics = prometheus.scrape();
        assertTrue(metrics.contains("grpc_server_seconds_bucket"));
        assertTrue(metrics.contains("spring_rabbit_listener_seconds_bucket"));
    }

    private static void assertAudit(CapturedOutput output, String who, String result) {
        var lines = output.getOut().lines().filter(l -> l.contains("action=GRPC") && l.contains(who)).toList();
        assertEquals(1, lines.size(), who);
        JsonNode log = JsonMapper.shared().readTree(lines.get(0));
        assertEquals("AUDIT", log.get("logger").asString());
        assertEquals(true, log.get("message").asString().contains(result), lines.get(0));
        assertEquals(TRACE_ID, log.path("traceId").asString(), "deve continuar o trace de quem chamou: " + lines.get(0));
    }
}

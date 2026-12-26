package com.aisafe.config;


import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Testa o controlo de acesso (RBAC) com a cadeia de segurança real do serviço e tokens no formato do Keycloak. */
@SpringBootTest
@ActiveProfiles("test")
class RbacSecurityTest {

    private static final String AIRPORTS_URL = "/api/airports/grouped";
    private static final String ROUTES_URL = "/api/routes/active/sorted";

    private static final String AIRPORT_JSON = """
            {"iataCode": "OPO", "name": "Sá Carneiro", "city": "Porto", "country": "Portugal",
             "timezone": "Europe/Lisbon", "status": "OPERATIONAL"}""";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** JWT simulado com realm_access.roles, convertido em authorities pelo conversor real. */
    private static RequestPostProcessor keycloakUser(String role) {
        return jwt()
                .jwt(token -> token.claim("realm_access", Map.of("roles", List.of("offline_access", role))))
                .authorities(KeycloakJwtAuthenticationConverter::authorities);
    }

    @Test
    void semTokenDevolve401() throws Exception {
        mvc.perform(get(AIRPORTS_URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROUTES_URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenInvalidoDevolve401() throws Exception {
        mvc.perform(get(AIRPORTS_URL).header("Authorization", "Bearer token.invalido.qualquer"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0} GET {1} -> {2}")
    @CsvSource({
            "ADMIN,                /api/airports/grouped,            200",
            "FLIGHT_PLANNER,       /api/airports/grouped,            200",
            "AUDITOR,              /api/airports/grouped,            200",
            "SERVICE,              /api/airports/grouped,            200",
            "MAINTENANCE_ENGINEER, /api/airports/grouped,            403",
            "ADMIN,                /api/routes/active/sorted,        200",
            "FLIGHT_PLANNER,       /api/routes/active/sorted,        200",
            "AUDITOR,              /api/routes/active/sorted,        200",
            "SERVICE,              /api/routes/active/sorted,        403",
            "MAINTENANCE_ENGINEER, /api/routes/active/sorted,        403",
            "ADMIN,                /api/airports/statistics/busiest, 200",
            "AUDITOR,              /api/airports/statistics/busiest, 200",
            "FLIGHT_PLANNER,       /api/airports/statistics/busiest, 403",
            // Roles do P2 num token do Keycloak não dão acesso
            "ATCC,                 /api/routes/active/sorted,        403",
            "BACKOFFICE,           /api/airports/statistics/busiest, 403",
    })
    void leitura(String role, String url, int expected) throws Exception {
        mvc.perform(get(url).with(keycloakUser(role))).andExpect(status().is(expected));
    }

    @ParameterizedTest(name = "{0} {1} {2} -> permitido={3}")
    @CsvSource({
            "ADMIN,                POST,  /api/routes,              true",
            "FLIGHT_PLANNER,       POST,  /api/routes,              true",
            "AUDITOR,              POST,  /api/routes,              false",
            "MAINTENANCE_ENGINEER, POST,  /api/routes,              false",
            "SERVICE,              POST,  /api/routes,              false",
            "FLIGHT_PLANNER,       PUT,   /api/routes/1,            true",
            "AUDITOR,              PUT,   /api/routes/1,            false",
            "FLIGHT_PLANNER,       PATCH, /api/routes/1/deactivate, true",
            "AUDITOR,              PATCH, /api/routes/1/deactivate, false",
            "ADMIN,                POST,  /api/airports,            true",
            "FLIGHT_PLANNER,       POST,  /api/airports,            false",
            "AUDITOR,              POST,  /api/airports,            false",
            "AUDITOR,              POST,  /api/airports/detailed,   false",
            "AUDITOR,              PATCH, /api/airports/OPO/status?status=CLOSED, false",
            "AUDITOR,              PATCH, /api/airports/OPO/details, false",
    })
    void escrita(String role, String method, String url, boolean allowed) throws Exception {
        // Corpo válido: o @PreAuthorize só corre depois de o corpo ser lido, e um 400 esconderia o resultado
        String body = url.startsWith("/api/airports") ? AIRPORT_JSON : "{}";
        int status;
        try {
            status = mvc.perform(request(HttpMethod.valueOf(method), url)
                            .contentType(MediaType.APPLICATION_JSON).content(body)
                            .with(keycloakUser(role)))
                    .andReturn().getResponse().getStatus();
        } catch (ServletException e) {
            status = 500; // exceção do caso de uso (ex.: a rota não existe): já passou a segurança
        }
        if (allowed) {
            assertFalse(Set.of(400, 401, 403).contains(status), "status inesperado: " + status);
        } else {
            assertEquals(403, status);
        }
    }
}

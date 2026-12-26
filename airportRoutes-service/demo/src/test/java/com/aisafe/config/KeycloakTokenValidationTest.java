package com.aisafe.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tokens RS256 reais validados pelo JwtDecoder do serviço; as chaves vêm de um JWKS local em vez do Keycloak. */
@SpringBootTest
@ActiveProfiles("test")
class KeycloakTokenValidationTest {

    private static final String ISSUER = "https://keycloak.test/realms/aisafe";
    private static final String AUDIENCE = "airport-routes-service";
    private static final String ROUTES_URL = "/api/routes/active/sorted";
    private static final String DEV_SECRET = "dev-only-change-me-aisafe-jwt-secret-32bytes-min";

    private static RSAKey key;
    private static HttpServer jwks;

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @DynamicPropertySource
    static void keycloak(DynamicPropertyRegistry registry) throws Exception {
        key = new RSAKeyGenerator(2048).keyID("k1").generate();
        byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwks = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        jwks.createContext("/certs", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        jwks.start();
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://localhost:" + jwks.getAddress().getPort() + "/certs");
        registry.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> AUDIENCE);
    }

    @AfterAll
    static void stop() {
        jwks.stop(0);
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static JWTClaimsSet claims(String issuer, String audience, Instant expiresAt) {
        return new JWTClaimsSet.Builder()
                .issuer(issuer).audience(audience).subject("uuid-1")
                .issueTime(Date.from(expiresAt.minusSeconds(300))).expirationTime(Date.from(expiresAt))
                .claim("preferred_username", "ana")
                .claim("realm_access", Map.of("roles", List.of("FLIGHT_PLANNER")))
                .claim("role", "ADMIN")
                .build();
    }

    private static Instant valid() {
        return Instant.now().plusSeconds(300);
    }

    private static String rs256(RSAKey signingKey, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
        jwt.sign(new RSASSASigner(signingKey));
        return jwt.serialize();
    }

    private void expectStatus(String token, int expected) throws Exception {
        mvc.perform(get(ROUTES_URL).header("Authorization", "Bearer " + token)).andExpect(status().is(expected));
    }

    @Test
    void tokenValidoEAceite() throws Exception {
        expectStatus(rs256(key, claims(ISSUER, AUDIENCE, valid())), 200);
    }

    @Test
    void outroIssuerERecusado() throws Exception {
        expectStatus(rs256(key, claims("https://outro/realms/aisafe", AUDIENCE, valid())), 401);
    }

    @Test
    void outraAudienceERecusada() throws Exception {
        expectStatus(rs256(key, claims(ISSUER, "account", valid())), 401);
    }

    @Test
    void tokenExpiradoERecusado() throws Exception {
        expectStatus(rs256(key, claims(ISSUER, AUDIENCE, Instant.now().minusSeconds(300))), 401);
    }

    @Test
    void assinaturaDeOutraChaveERecusada() throws Exception {
        RSAKey other = new RSAKeyGenerator(2048).keyID("k1").generate();
        expectStatus(rs256(other, claims(ISSUER, AUDIENCE, valid())), 401);
    }

    @Test
    void tokenHs256DoAuthServiceERecusado() throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims(ISSUER, AUDIENCE, valid()));
        jwt.sign(new MACSigner(DEV_SECRET));
        expectStatus(jwt.serialize(), 401);
    }
}

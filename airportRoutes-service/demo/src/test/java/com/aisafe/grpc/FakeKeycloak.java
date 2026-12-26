package com.aisafe.grpc;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** Emissor de tokens RS256 no formato do Keycloak, com o JWKS servido em localhost. */
final class FakeKeycloak implements AutoCloseable {

    private static final String ISSUER = "https://keycloak.test/realms/aisafe";
    private static final String AUDIENCE = "airport-routes-service";

    private final RSAKey key;
    private final HttpServer jwks;

    FakeKeycloak() throws Exception {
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
    }

    void register(DynamicPropertyRegistry registry) {
        String prefix = "spring.security.oauth2.resourceserver.jwt.";
        registry.add(prefix + "issuer-uri", () -> ISSUER);
        registry.add(prefix + "jwk-set-uri", () -> "http://localhost:" + jwks.getAddress().getPort() + "/certs");
        registry.add(prefix + "audiences", () -> AUDIENCE);
    }

    String token(String role) throws Exception {
        return token(role, Instant.now().plusSeconds(300));
    }

    String token(String role, Instant expiresAt) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(AUDIENCE).subject("uuid-1")
                        .claim("preferred_username", "user-" + role)
                        .claim("realm_access", Map.of("roles", List.of(role)))
                        .expirationTime(Date.from(expiresAt)).build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @Override
    public void close() {
        jwks.stop(0);
    }
}

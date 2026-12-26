package com.aisafe.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.JwkSetUriJwtDecoderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

/**
 * Modo por omissão (P3): tokens emitidos pelo Keycloak.
 * O JwtDecoder é o do Spring Boot, configurado por spring.security.oauth2.resourceserver.jwt.*:
 * valida assinatura (JWKS), issuer, audience e expiração.
 */
@Configuration
@ConditionalOnProperty(name = "aisafe.security.mode", havingValue = "keycloak", matchIfMissing = true)
public class KeycloakSecurityConfig {

    /** As chaves públicas do Keycloak são lidas com a truststore dos serviços AISafe (CA interna). */
    @Bean
    public JwkSetUriJwtDecoderBuilderCustomizer keycloakTlsCustomizer(
            @Value("${aisafe.tls.truststore}") String truststore,
            @Value("${aisafe.tls.truststore-password}") String truststorePassword) {
        return builder -> builder.restOperations(
                new RestTemplate(SecureHttp.requestFactory(truststore, truststorePassword)));
    }

    @Bean
    public KeycloakJwtAuthenticationConverter jwtAuthenticationConverter() {
        return new KeycloakJwtAuthenticationConverter();
    }
}

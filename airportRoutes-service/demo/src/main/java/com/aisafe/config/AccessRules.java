package com.aisafe.config;

/**
 * Regras RBAC deste serviço (expressões para @PreAuthorize), num único sítio.
 *
 * Roles do P3 (Keycloak): ADMIN, FLIGHT_PLANNER, MAINTENANCE_ENGINEER e AUDITOR (só leitura).
 * MAINTENANCE_ENGINEER não aparece em nenhuma regra: tal como MAINTENANCE_TECH no P2, não tem acesso a este serviço.
 * SERVICE é a role técnica das chamadas entre serviços (só leitura de aeroportos).
 *
 * ATCC e BACKOFFICE são roles do P2: só existem com aisafe.security.mode=legacy, porque o
 * KeycloakJwtAuthenticationConverter as ignora. Remover quando o auth-service for desligado.
 */
public final class AccessRules {

    public static final String READ_AIRPORTS =
            "hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'AUDITOR', 'SERVICE', 'ATCC', 'BACKOFFICE')";
    public static final String WRITE_AIRPORTS = "hasAnyRole('ADMIN', 'BACKOFFICE')";
    public static final String READ_AIRPORT_STATISTICS = "hasAnyRole('ADMIN', 'AUDITOR', 'BACKOFFICE')";

    public static final String READ_ROUTES = "hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'AUDITOR', 'ATCC')";
    public static final String CREATE_ROUTES = "hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'ATCC')";
    public static final String UPDATE_ROUTES = "hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'ATCC', 'BACKOFFICE')";

    /** Roles que podem usar métodos HTTP de escrita (barreira extra no SecurityConfig). */
    static final String[] WRITER_ROLES = {"ADMIN", "FLIGHT_PLANNER", "ATCC", "BACKOFFICE"};

    private AccessRules() {}
}

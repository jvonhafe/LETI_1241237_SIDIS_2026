# AISafe — Matriz de Controlo de Acesso e Fluxos de Autenticação (WP4)

**Grupo:** 3DB-G03 | **Variantes:** R0 (Night Curfew), A3 (Status object), F3 (Airports outage), D1 (Blue-Green + T2 contract), Q3 (Accountability + Capacity)

---

## 1. Roles do Realm Keycloak (`aisafe`)

| Role | Descrição | Princípio de Menor Privilégio |
| :--- | :--- | :--- |
| `ADMIN` | Administração global do sistema, modelos, aeroportos e rotas. | Acesso total de escrita e leitura. |
| `FLIGHT_PLANNER` | Planeamento e gestão de operações de voo (inicia a SFO Saga). | Escrita em voos; leitura de aeronaves, aeroportos e rotas. |
| `MAINTENANCE_ENGINEER` | Gestão de registos de manutenção e estado operacional de aeronaves. | Escrita em manutenção/aeronaves; leitura de frotas e histórico. |
| `AUDITOR` | Auditoria e conformidade aeronáutica. | **Estritamente só leitura** (`GET`), incluindo o histórico de eventos (*Event Store*) e consultas temporais (`?at=`). |
| `SERVICE` | Identidade máquina-para-máquina (OAuth2 *Client Credentials*). | Exclusivo para endpoints internos e chamadas síncronas (REST/gRPC) entre microsserviços. |

---

## 2. Matriz de Controlo de Acesso (Role × Endpoint)

> **Legenda:** `✅` Permitido | `❌` Negado (`403 Forbidden`) | `—` Não aplicável

### 2.1 `flight-ops-service` (Orquestrador da SFO Saga)

| Método e Endpoint | `ADMIN` | `FLIGHT_PLANNER` | `MAINTENANCE_ENGINEER` | `AUDITOR` | `SERVICE` | Notas |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| `POST /api/v3/flights` | ✅ | ✅ | ❌ | ❌ | ❌ | Inicia a SFO Saga (T1 → T2 → T3 → T4). Rejeita com `401` sem JWT. |
| `GET /api/v3/flights` | ✅ | ✅ | ✅ | ✅ | ✅ | Query side (CQRS). Devolve dados *stale* com header se `airportRoutes` falhar. |
| `GET /api/v3/flights/{id}` | ✅ | ✅ | ✅ | ✅ | ✅ | API v3 (variante A3: objeto `status`). |
| `GET /api/v2/flights` | ✅ | ✅ | ✅ | ✅ | ❌ | Mantido por compatibilidade; inclui headers `Deprecation` e `Sunset`. |
| `DELETE /api/v3/flights/{id}` | ✅ | ✅ | ❌ | ❌ | ❌ | Cancela operação e dispara compensação se aplicável. |
| `GET /actuator/health/**` | Pública | Pública | Pública | Pública | Pública | Liveness / Readiness probes (Kubernetes). |
| `GET /actuator/prometheus` | Interna | Interna | Interna | Interna | Interna | Recolha de métricas (rede interna do cluster). |

### 2.2 `aircraft-service` (Event Sourcing & Manutenção)

| Método e Endpoint | `ADMIN` | `FLIGHT_PLANNER` | `MAINTENANCE_ENGINEER` | `AUDITOR` | `SERVICE` | Notas |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| `GET /api/v3/aircraft/{id}/state?at={iso}` | ✅ | ✅ | ✅ | ✅ | ✅ | **Consulta temporal (WP1 c)**: reconstrói estado a partir do *Event Store*. |
| `GET /api/v3/aircraft/{id}/events` | ✅ | ❌ | ✅ | ✅ | ❌ | Histórico imutável de eventos (inclui *principal* extraído do JWT). |
| `POST /api/aircraft` | ✅ | ❌ | ❌ | ❌ | ❌ | Registo de nova aeronave (gera `AircraftRegistered`). |
| `GET /api/aircraft` | ✅ | ✅ | ✅ | ✅ | ✅ | Leitura do *read model* (CQRS). |
| `POST /api/aircraft-models` | ✅ | ❌ | ❌ | ❌ | ❌ | Registo de modelo de aeronave. |
| `GET /api/aircraft-models` | ✅ | ✅ | ✅ | ✅ | ✅ | Leitura de modelos. |
| `POST /api/maintenance-records` | ✅ | ❌ | ✅ | ❌ | ❌ | Registo de manutenção (gera `MaintenanceRecorded`). |
| `PUT /api/maintenance-records/{id}/close` | ✅ | ❌ | ✅ | ❌ | ❌ | Fecha manutenção e pode retornar aeronave ao serviço. |
| `GET /api/maintenance-records` | ✅ | ✅ | ✅ | ✅ | ✅ | Leitura de registos de manutenção. |
| `POST /api/internal/aircraft/{id}/rebuild-projection` | ✅ | ❌ | ❌ | ❌ | ❌ | Reconstrói *read model* a partir do stream de eventos (WP1 c). |

### 2.3 `airportRoutes-service` (REST + gRPC Interno)

| Método e Endpoint | `ADMIN` | `FLIGHT_PLANNER` | `MAINTENANCE_ENGINEER` | `AUDITOR` | `SERVICE` | Notas |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| `POST /api/airports` | ✅ | ❌ | ❌ | ❌ | ❌ | Registo de aeroporto (inclui *curfew* R0 e slots/hora). |
| `PUT /api/airports/{id}` | ✅ | ❌ | ❌ | ❌ | ❌ | Atualização de aeroporto/estado. |
| `GET /api/airports` | ✅ | ✅ | ✅ | ✅ | ✅ | Leitura de aeroportos. |
| `POST /api/routes` | ✅ | ❌ | ❌ | ❌ | ❌ | Criação de rota. |
| `PUT /api/routes/{id}` / `PATCH .../deactivate` | ✅ | ❌ | ❌ | ❌ | ❌ | Alteração ou desativação de rota. |
| `GET /api/routes` | ✅ | ✅ | ✅ | ✅ | ✅ | Leitura de rotas. |
| `gRPC AirportRoutesService/*` | ❌ | ❌ | ❌ | ❌ | ✅ | Chamada síncrona interna protegida por **mTLS + Client Credentials**. |

---

## 3. Validação Local de JWT (Zero-Trust)

Todos os microsserviços atuam como **OAuth2 Resource Servers** e validam **localmente** cada token JWT (sem chamar o Keycloak a cada pedido):
1. **Assinatura:** verificada com a chave pública obtida via JWKS (`issuer-uri`).
2. **Issuer (`iss`):** tem de corresponder exatamente ao realm `aisafe` no Keycloak.
3. **Audience (`aud`):** tem de conter `aisafe-api` (injetado pelo *audience mapper*).
4. **Expiração (`exp` / `nbf`):** tokens expirados ou ainda não válidos são rejeitados com `401 Unauthorized`.

---

## 4. Fluxos de Autenticação

### 4.1 Utilizador → Microsserviço (External HTTP REST)
```mermaid
sequenceDiagram
    actor U as Utilizador (Postman/Browser)
    participant KC as Keycloak (realm: aisafe)
    participant FO as flight-ops-service

    U->>KC: POST /token (credentials / auth code)
    KC-->>U: JWT Access Token (iss, aud=aisafe-api, realm_access.roles, sub)
    U->>FO: POST /api/v3/flights (Authorization: Bearer <JWT>)
    FO->>FO: Valida assinatura (JWKS), iss, aud, exp localmente
    FO->>FO: Verifica @PreAuthorize (FLIGHT_PLANNER ou ADMIN)
    FO-->>U: 202 Accepted (SFO Saga iniciada)
```

### 4.2 Serviço → Serviço (OAuth2 Client Credentials + mTLS)
```mermaid
sequenceDiagram
    participant FO as flight-ops-service
    participant KC as Keycloak (realm: aisafe)
    participant AR as airportRoutes-service

    FO->>KC: POST /token (grant_type=client_credentials, client_id, client_secret)
    KC-->>FO: Service JWT (sub=service-account-flight-ops-service, roles=[SERVICE], aud=aisafe-api)
    FO->>AR: Chamada REST/gRPC sobre mTLS (certificados CA privada SHA-256) + Bearer <Service JWT>
    AR->>AR: Verifica certificado cliente (mTLS) + valida JWT (role=SERVICE)
    AR-->>FO: Resposta (200 OK / gRPC OK)
```

---

## 5. Decisão de Arquitetura: Token do Utilizador vs. Token de Serviço

O enunciado do WP4 exige a discussão entre **propagar o token do utilizador** e **obter um token de serviço (Client Credentials)**.

| Critério | Propagação do Token do Utilizador | OAuth2 Client Credentials (Token de Serviço) |
| :--- | :--- | :--- |
| **Auditoria (*Accountability*)** | Mantém o `sub` do utilizador original em todas as chamadas. | Identifica o serviço chamador (`service-account-*`); o utilizador original tem de ser passado via header/payload. |
| **Superfície de ataque** | Se um serviço intermédio for comprometido, o atacante herda todos os privilégios do utilizador. | Menor privilégio: o serviço só tem a role `SERVICE` e só acede aos endpoints internos permitidos. |
| **Expiração em fluxos assíncronos (Sagas)** | Risco elevado de o JWT do utilizador expirar antes de um *retry* ou compensação terminar. | O serviço pede um token fresco sempre que precisa (independente da sessão do utilizador). |
| **Decisão no AISafe (G03)** | **Não usado em chamadas internas.** Usado apenas na fronteira externa (e o `sub` do utilizador é registado nos eventos do *Event Store* para auditoria — WP1 c). | **Usado em todas as chamadas síncronas serviço-a-serviço** (`flight-ops` → `airportRoutes` via REST/gRPC). |

---

## 6. Mapeamento de Roles Legadas (Assignment 2 → Assignment 3)

Durante a migração para o Keycloak (ADR de migração `auth-service` → Keycloak), foram identificadas roles antigas do Assignment 2 que **não existem** no novo realm e devem ser consolidadas nas roles obrigatórias do WP4:

| Role Legada (A2) | Role Keycloak (A3) |
| :--- | :--- |
| `ATCC` | `FLIGHT_PLANNER` |
| `BACKOFFICE` | `ADMIN` |
| `MAINTENANCE_TECH`, `MAINTENANCE_SUPERVISOR` | `MAINTENANCE_ENGINEER` |
| *(nova)* | `AUDITOR` |
| `SERVICE` | `SERVICE` |
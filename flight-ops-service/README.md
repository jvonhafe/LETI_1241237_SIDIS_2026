# Flight Ops Service

Serviço responsável pela gestão de operações de voo e iniciação de sagas (coreografia via RabbitMQ) no projeto **Aisafe**.

## Pré-requisitos

* **Java 25** (ou versão configurada no projeto)
* **Keycloak** a correr em `http://localhost:8080`
    * Realm: `aisafe`
    * Client ID: `flight-ops-client`
    * Utilizador de teste: `admin` / `admin` com a role **`ADMIN`** atribuída
* **RabbitMQ** a correr em `localhost:5672`

## Portas e Endpoints

* **API REST (HTTPS):** `https://localhost:8083`
    * `POST /api/v3/flights` — Inicia uma nova saga de voo (`202 Accepted`, estado inicial `OPS_PENDING_ROUTE_SLOT`)
    * `GET /api/v3/flights` — Lista os voos/sagas persistidos (H2)
    * `GET /api/flights` — Endpoint de listagem (protegido por `@PreAuthorize`)
* **Actuator / Prometheus:** `https://localhost:18083/actuator/prometheus`
    * Métricas principais: `sfo_sagas_started_total`, `sfo_sagas_completed_total`, `sfo_sagas_compensated_total`
* **Swagger UI:** `https://localhost:8083/swagger-ui.html`

> **Nota TLS:** Os serviços utilizam certificados autoassinados em `localhost`. Nos pedidos via `curl`, usar a flag `-k`.

## RabbitMQ (Coreografia de Sagas)

* **Exchange:** `aisafe.saga.exchange`
* **Tipo:** **`topic`** (`TopicExchange`)
* Todos os serviços consumidores (ex.: `airportRoutes-service`) devem declarar a exchange `aisafe.saga.exchange` com o tipo `topic` para evitar o erro `406 PRECONDITION_FAILED`.

## Como Testar (PowerShell)

### 1. Obter Token JWT (Keycloak)

```powershell
$resp = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/realms/aisafe/protocol/openid-connect/token" `
  -ContentType "application/x-www-form-urlencoded" `
  -Body @{
    grant_type = "password"
    client_id  = "flight-ops-client"
    username   = "admin"
    password   = "admin"
  }
$TOKEN =$resp.access_token
```

### 2. Criar um Voo (Iniciar Saga)

```powershell
$body = @{
  flightNumber         = "TP123"
  originIata           = "OPO"
  destinationIata      = "LIS"
  aircraftRegistration = "CS-TNA"
  scheduledDeparture   = "2026-12-28T10:00:00Z"
  scheduledArrival     = "2026-12-28T11:00:00Z"
  aircraftCategory     = "MEDIUM"
} | ConvertTo-Json

$body | curl.exe -k -i -X POST https://localhost:8083/api/v3/flights `
  -H "Authorization: Bearer $TOKEN" `
  -H "Content-Type: application/json" `
  --data-binary "@-"
```

### 3. Listar Voos

```powershell
curl.exe -k https://localhost:8083/api/v3/flights -H "Authorization: Bearer $TOKEN"
```

### 4. Validar Métricas no Prometheus

```powershell
curl.exe -k https://localhost:18083/actuator/prometheus `
  -H "Authorization: Bearer $TOKEN" | Select-String "sfo_sagas"
```

### 5. Validar Segurança (sem token)

```powershell
# Deve devolver 401 Unauthorized
curl.exe -k -i -X POST https://localhost:8083/api/v3/flights -H "Content-Type: application/json" -d "{}"

# Deve devolver 403 Access denied
curl.exe -k -i https://localhost:8083/api/flights
```
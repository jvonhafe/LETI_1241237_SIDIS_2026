# Arquitetura e Design - Flight Operations Service

## 1. Segregação Dirigida pelo Domínio (Domain-Driven Segregation)
O `flight-ops-service` atua como o orquestrador central das operações de voo no ecossistema AISafe. A sua principal responsabilidade é a gestão da entidade `ScheduledFlight` e a iniciação de sagas de operações de voo (`v3`). Este microsserviço isola a lógica de negócio do agendamento operacional, não mantendo réplicas locais de aeroportos ou aeronaves, garantindo assim um baixo acoplamento.

## 2. Arquitetura CQRS, Coreografia de Sagas e RabbitMQ
Para suportar múltiplas instâncias com bases de dados H2 isoladas (**Database-per-Service**) e coordenação assíncrona entre microsserviços, o serviço utiliza **RabbitMQ** (`localhost:5672`):

- **Escrita vs. Leitura (CQRS):** Operações de escrita (`POST`, `PUT`, `DELETE`) atualizam o modelo de escrita (`ScheduledFlight`) e o modelo de leitura local (`FlightReadModel`), publicando um `FlightEvent` (`CREATED`, `UPDATED`, `DELETED`). As leituras (`GET`) consultam o `FlightReadModel` local da instância.
- **Sincronização CQRS (`FanoutExchange`):** Os eventos de domínio são enviados para o `FanoutExchange` (`flight.events.exchange`). Cada instância declara uma fila exclusiva, não-durável e `auto-delete` com sufixo único (`UUID`). O `FlightEventListener` atualiza o `FlightReadModel` local ao receber o evento.
- **Coreografia de Sagas (`TopicExchange`):** O endpoint `POST /api/v3/flights` (`202 Accepted`) inicia uma nova saga com estado inicial `OPS_PENDING_ROUTE_SLOT` e publica eventos na exchange **`aisafe.saga.exchange`** do tipo **`topic`** (`TopicExchange`). Todos os serviços consumidores (ex.: `airportRoutes-service`) devem declarar esta exchange como `topic` para evitar o erro `406 PRECONDITION_FAILED`.
- **Consistência Eventual e Tolerância a Falhas:** A sincronização entre instâncias (ex.: portas `8083` e `8085`) é eventualmente consistente, com autonomia da base H2 local e reconexão automática ao broker.

## 3. Agregação Externa e Comunicação Peer-to-Peer (P2P)
Para compor vistas detalhadas de voos com dados externos, o serviço mantém comunicação P2P com outros microsserviços:
- **Agregação Dinâmica:** Através do `RestTemplateConfig`, efetua chamadas ao `aircraft-service` (`8081`) e ao `airportRoutes-service` (`8091`) para enriquecer os detalhes do voo.
- **Resiliência:** Trata falhas parciais nos serviços externos, permitindo devolver informação parcial quando algum serviço externo não responde.

## 4. Segurança (Keycloak OAuth2 / JWT RS256 + RBAC)
- **OAuth2 Resource Server:** Protege os endpoints sobre HTTPS validando tokens JWT (assinatura **RS256**) emitidos pelo **Keycloak** (`http://localhost:8080`, realm `aisafe`, client `flight-ops-client`).
- **Controlo de Acessos (RBAC):** Aplica `@PreAuthorize` com perfis (`ADMIN`, `ATCC`, `SERVICE`, entre outros). Pedidos sem token a `POST /api/v3/flights` devolvem `401 Unauthorized` e a `GET /api/flights` devolvem `403 Access denied`.
- **Propagação de Identidade:** Repassa o token JWT no `RestTemplate` nas chamadas a serviços externos para manter o contexto de autenticação.

## 5. Observabilidade (Actuator & Prometheus)
- Exposição de métricas e estado via **Spring Boot Actuator** na porta **`18083`** (`/actuator/prometheus`).
- Métricas de sagas monitorizadas:
    - `sfo_sagas_started_total`
    - `sfo_sagas_completed_total`
    - `sfo_sagas_compensated_total`
- Documentação interativa da API disponível via **Swagger UI** em `https://localhost:8083/swagger-ui.html`.

## 6. Deployment
1. Iniciar o **RabbitMQ** (`localhost:5672`).
2. Iniciar o **Keycloak** (`http://localhost:8080`, realm `aisafe`).
3. Iniciar a primeira instância do `flight-ops-service` (`8083`, Actuator `18083`):
   `mvn spring-boot:run`
4. Iniciar a segunda instância (`8085`) com base de dados H2 isolada:
   `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.port=8085"`
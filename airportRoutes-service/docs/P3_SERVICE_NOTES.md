# Notas do airport-routes-service para o relatório E5

Texto para adaptar ao relatório (máx. 25 páginas). O que ainda não foi feito está na secção 10.

## 1. Arquitetura

O `airport-routes-service` gere aeroportos, rotas e slots de partida. No P3 passou a participar na saga SFO como passo **T2**: valida a rota e reserva um slot, ou liberta-o em compensação.

- **Dados:** uma BD partilhada pelas réplicas; a reserva bloqueia a linha do aeroporto de partida ([ADR 1](adr/0001-bd-partilhada-e-lock-pessimista.md)).
- **Saga:** comandos numa fila partilhada, com DLQ e idempotência ([ADR 3](adr/0003-fila-partilhada-dlq-idempotencia.md)).
- **R0:** partidas dentro do curfew noturno são rejeitadas ([ADR 2](adr/0002-r0-night-curfew.md)).
- **Segurança:** Keycloak, roles centralizadas, mTLS e auditoria ([ADR 4](adr/0004-seguranca-keycloak-mtls-auditoria.md)).
- **Integração síncrona:** gRPC só de leitura ([ADR 5](adr/0005-grpc-interno.md)).
- **Observabilidade:** métricas Prometheus, traces OTLP e logs JSON com `traceId` e `sagaId`.

O T2 verifica, por esta ordem: rota existe → rota ativa → aeroportos operacionais → certificação → curfew → slots.

Diagramas em `docs/`: `c4_level1_context`, `c4_level2_context`, `c4_level3_components`, `p3_t2_saga` e `p3_gaum_choreography` (só desenho).
Para gerar as imagens em Windows: `java -jar plantuml.jar -charset UTF-8 -tpng docs/*.puml` (sem `-charset`, os acentos saem trocados; os C4 precisam também de Graphviz ou de `-Playout=smetana`).

## 2. Parâmetros G = 3

| Parâmetro | Valor | Onde se aplica |
|---|---|---|
| Variante R0 | Night Curfew | **Este serviço** |
| Repetições | 2 | Orquestrador (`flight-ops`) |
| Circuit breaker | 55% em 13 chamadas | Clientes deste serviço (`flight-ops`) |
| Timeout | 950 ms | Clientes deste serviço (`flight-ops`) |
| Turnaround | 33 min | Não usado neste serviço |
| Snapshot | a cada 8 eventos | Não usado: este serviço não tem *event sourcing* |

Variantes: R0, D1 (Blue-Green e Pact), F3, Q3. Extras de 4 alunos: HPA e gRPC.
**A3 (breaking change API v3):** implementada no `flight-ops-service` (`/api/v3/flights`). A API deste serviço não tem versões.

## 3. Q3 — Segurança e accountability

A matriz de permissões está em [SECURITY.md](SECURITY.md#2-autorização). Cada pedido REST e gRPC, aceite ou recusado, fica na auditoria com utilizador, role, resultado e `traceId`.

## 4. Q3 — Performance efficiency: objetivos

Medido em 2026-12-26 num cluster k3s de um só nó, dentro do Docker Desktop, num portátil com 16 GB de RAM quase toda ocupada. **Os números são desse portátil, não de um ambiente de produção.**
Carga: subida de 1 min até 120 pedidos REST por segundo e 3 min constante, mais 10 chamadas gRPC por segundo. As 2 réplicas iniciais estavam quentes e cada pod tem um limite de 0,5 CPU.

| SLI | SLO proposto | Teste completo (4 min) | Último minuto, com 5 réplicas |
|---|---|---|---|
| Latência REST (GET), p95 | ≤ 300 ms | **920 ms ✗** | 111 ms ✓ |
| Latência gRPC, p99 | ≤ 950 ms, o timeout do cliente | **4 972 ms ✗** | 15 ms ✓ |
| Pedidos REST sem erro 5xx | ≥ 99,5% | 100% ✓ | 100% ✓ |

A coluna do teste completo é medida no cliente e conta o tempo de espera; a do último minuto é medida no servidor. No servidor, o teste completo deu p95 de 452 ms no REST e p99 de 3,4 s no gRPC.

| Outros SLI | SLO proposto | Medido |
|---|---|---|
| Processamento de mensagens RabbitMQ, p95 | ≤ 500 ms | 298 ms ✓, ao recuperar da F3 (inclui os eventos de domínio) |
| Reservas acima da capacidade | 0 | 0 ✓: 30 comandos para 2 slots, 2 réplicas, PostgreSQL → 2 `APPROVED`, 28 `SLOT_UNAVAILABLE` |
| Réplicas do HPA sob carga | 2 → até 5, com CPU > 60% | 2 → 4 → 5 ✓ |

**Resultado no cliente:** 25 205 pedidos REST, 98,36% com sucesso. Houve 2 timeouts, e 412 pedidos não chegaram a ser enviados porque já havia 200 à espera. No gRPC, 2 400 chamadas, todas com sucesso.

**Escalada do HPA**

| Hora | CPU (% do *request*) | Réplicas | Prontas |
|---|:-:|:-:|:-:|
| 12:36:47 (início) | 10% | 2 | 2 |
| 12:37:44 | 115% | 2 | 2 |
| 12:38:03 | 115% | 4 | 2 |
| 12:38:31 | 200% | 5 | 2 |
| 12:39:01 | 188% | 5 | 4 |
| 12:39:30 | 198% | 5 | 5 |
| 12:40:55 (fim) | 42% | 5 | 5 |

**Análise.** Com 5 réplicas quentes, os SLOs cumprem-se. Falham durante a escalada: as 2 réplicas iniciais ficaram no limite de CPU durante quase 2 minutos, porque o HPA demorou a reagir e cada pod levou cerca de 1 minuto a ficar pronto. As ligações à BD também esgotaram (até 156 pedidos à espera de uma).
Melhorias possíveis, por testar: `minReplicas: 3`, limite de CPU mais alto (o arranque da JVM é o que mais consome) ou um alvo do HPA abaixo de 60%.

Consultas Prometheus (no dashboard do Grafana, com janelas de 30 s):

```promql
# REST p95
histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{application="airport-routes-service",method="GET"}[5m])))
# gRPC p99
histogram_quantile(0.99, sum by (le) (rate(grpc_server_seconds_bucket{application="airport-routes-service"}[5m])))
# Listeners RabbitMQ p95 (inclui os eventos de domínio, não só o T2)
histogram_quantile(0.95, sum by (le) (rate(spring_rabbit_listener_seconds_bucket{application="airport-routes-service"}[5m])))
# Taxa de sucesso REST
1 - sum(rate(http_server_requests_seconds_count{application="airport-routes-service",status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count{application="airport-routes-service"}[5m]))
```

## 5. F3 — serviço indisponível durante 2 minutos

Comportamento esperado: os comandos T2 acumulam-se na fila durável e são processados no regresso. As chamadas REST e gRPC falham, e o circuit breaker do `flight-ops` deve abrir. A saga só espera se o seu prazo for maior do que a falha.

Medido em 2026-12-26 com `./t2.sh f3`, em `k8s/airport-routes/local/`: 0 réplicas durante 121 s, com um comando T2 por segundo, e depois 2 réplicas.

| Medida | Resultado |
|---|---|
| Comandos enviados durante a falha | 120 |
| Na fila `sfo.t2.reserve.commands` no fim da falha | 120 |
| Respostas depois do regresso | 120 `APPROVED`, nenhuma perdida |
| Última resposta | 65 s depois da ordem de repor, incluindo o arranque dos pods |
| REST e gRPC, num período de 200 s que inclui a falha | cerca de 90% dos pedidos falharam (timeout ou ligação recusada) |

A fila durável protege a saga; as chamadas síncronas não têm essa proteção. É por isso que o circuit breaker do `flight-ops` é necessário.
O orquestrador foi simulado: falta repetir a F3 com o `flight-ops-service`, para ver o circuit breaker a abrir e as sagas a terminar.

### D1 — troca Blue-Green sob carga

Medido em 2026-12-26 com `./bluegreen.sh`: blue → green → blue (rollback), com 20 pedidos REST e 10 chamadas gRPC por segundo. As duas cores usavam a mesma imagem.

| | Sem aquecimento | Com aquecimento |
|---|:-:|:-:|
| Pedidos REST com sucesso | 82,17% de 3 000 | **99,70% de 4 000** |
| Chamadas gRPC com sucesso | 67,93% de 1 500 | **99,80% de 2 000** |
| REST p95 | 6 355 ms | 141 ms |
| gRPC p95 | 6 169 ms | 2 177 ms |

O pod fica *ready* antes de estar rápido: uma JVM acabada de arrancar, com 0,5 CPU, não aguenta logo o tráfego todo. Por isso, cada cor recebe pedidos de aquecimento durante 45 s antes da troca (no primeiro teste, a própria blue também estava fria).
**Não é uma troca sem falhas:** mesmo com aquecimento, falharam 12 pedidos REST e 4 gRPC, por timeout. Não foi apurado em que momento da troca ocorreram.

## 6. Coreografia GAUM (WP1 b) — só desenho

Diagrama: `p3_gaum_choreography.puml`. **Não está implementado.** Nomes de eventos e filas são propostas a alinhar com o grupo.

Quando um voo é cancelado, o `flight-ops` publica `flight.cancelled` sem saber quem reage. Este serviço consome-o numa fila partilhada, liberta o slot e publica `slot.released`.
Não há um coordenador, ao contrário da saga SFO: cada serviço conhece só os eventos. Em troca, o estado global é mais difícil de seguir, e por isso o `sagaId` tem de ir em todos os eventos.

O que já existe e se reaproveita: `SlotReservation.release()`, que é idempotente, a tabela `processed_messages` e o padrão de DLQ. Falta a fila, o consumidor e o evento de saída.

## 7. Testes automatizados

`mvn -B clean test` em 2026-12-27: **129 testes, 0 falhas, 0 erros, 0 ignorados.**

| Classe | Testes | O que cobre |
|---|:-:|---|
| `SfoT2UseCaseTest` | 9 | regras e idempotência do T2 |
| `NightCurfewValidatorTest` | 5 | R0 |
| `SfoT2ReplyPactProviderTest` | 2 | contrato D1 gerado pelo `flight-ops-service` |
| `DemoDataSeederTest` | 2 | seed idempotente e cada resultado do T2 |
| `RbacSecurityTest` | 32 | permissões REST |
| `KeycloakTokenValidationTest` | 6 | assinatura, issuer, audience, expiração |
| `LegacySecurityModeTest` | 6 | permissões do P2 em modo legacy |
| `AuditLoggingFilterTest` | 6 | auditoria REST |
| `AirportRoutesGrpcTest` | 21 | RPCs, erros, permissões, auditoria e métricas gRPC |
| `AirportRoutesProtoContractTest` | 2 | contrato `.proto` |
| `GrpcMutualTlsTest` | 2 | mTLS no gRPC |
| `RestMutualTlsTest` | 2 | mTLS no REST, com as variáveis do ConfigMap |
| `ObservabilityTest` | 4 | Actuator, logs JSON, propagação do trace |
| `TransportPropertiesTest` | 4 | TLS do RabbitMQ e do gRPC por variáveis de ambiente |
| `DemoApplicationTests` | 1 | arranque do contexto |
| `SfoT2FlightOpsFormatTest` | 23 | JSON do `flight-ops-service`, formato antigo, `T2_RELEASE`, DLQ e `occurredAt` |
| `RabbitMQTopologyTest` | 2 | exchange *topic* e argumentos de `sfo.t2.replies` |

Os testes automáticos não usam RabbitMQ, PostgreSQL nem Keycloak reais. Isso foi verificado no cluster local (`k8s/airport-routes/local/`):

| Verificação | Resultado |
|---|---|
| RabbitMQ na 5671 | ligações TLS 1.2 |
| REST sem certificado de cliente | ligação recusada |
| REST com certificado, sem token | 401 |
| Token `ADMIN` do Keycloak | lê aeroportos e rotas, cria aeroportos (201) |
| Tokens `FLIGHT_PLANNER` e `AUDITOR` | leem aeroportos e rotas; criar aeroporto dá 403 |
| Token `SERVICE` | lê aeroportos; ler rotas e criar aeroporto dá 403 |

**Erro encontrado só no cluster:** faltava `server.ssl.trust-store`. Com `SERVER_SSL_CLIENT_AUTH=need`, o REST recusava todos os clientes, mesmo com um certificado válido. Está corrigido, e o `RestMutualTlsTest` falha sem a correção.

## 8. Integração com o `flight-ops-service`

O contrato completo dos comandos e respostas está no [README](../README.md#contrato-do-t2-com-o-flight-ops-service-pact-d1). O que mudou para integrar o orquestrador real (commit `39aa3c3`):

| Diferença encontrada | Solução neste serviço |
|---|---|
| Envia `originIata`, `destinationIata` e `scheduledDeparture`, não `routeId` e `departureTimeUtc` | Aceita as duas formas |
| Não envia `flightReference`, que é obrigatório na tabela | Grava o `sagaId` |
| Lê `commandType`, `approved` e `reason` | Acrescentados à resposta; os campos anteriores mantêm-se |
| Exige `occurredAt` com 3 casas decimais | Formato fixo |
| Declara a exchange como *topic* e `sfo.t2.replies` com DLX | Declarações iguais; num broker já usado, há que [apagar primeiro as antigas](../README.md#broker-já-usado-apagar-primeiro-a-exchange-e-a-fila-antigas) |

**Verificado com os dois serviços e um RabbitMQ 4.4.0 reais, em 2026-12-27.** Voos criados por `POST /api/v3/flights` no `flight-ops-service`, com aeronave `CAT_II` e os dados de demonstração deste serviço:

| Pedido | Resultado do T2 | Estado final no `flight-ops-service` |
|---|---|---|
| OPO → LIS, 14:30 UTC | `APPROVED` | `OPS_PENDING_AIRCRAFT`, com o pedido T3 publicado |
| OPO → LIS, 02:30 UTC (R0) | `NIGHT_CURFEW_VIOLATION` | `OPS_REJECTED`, com o motivo |
| OPO → XXX | `ROUTE_NOT_FOUND` | `OPS_REJECTED`, com o motivo |
| FNC → LIS, 3 voos na mesma hora (capacidade 2) | 2 `APPROVED`, 1 `SLOT_UNAVAILABLE` | 2 `OPS_PENDING_AIRCRAFT`, 1 `OPS_REJECTED` |
| T3 aprovado (resposta simulada) | – | `OPS_SCHEDULED` |
| T3 rejeitado (resposta simulada) | `RELEASED` | `OPS_CANCELLED`; um novo voo FNC → LIS ocupou o slot libertado |

No fim, as filas T2 e a `sfo.t2.commands.dlq` estavam vazias.

Condições do teste:
- Uma instância de cada serviço, BD H2 em memória, RabbitMQ local sem TLS e tokens do modo `legacy`.
- **O `aircraft-service` não participou:** as respostas T3 foram publicadas à mão, no formato que o `flight-ops-service` lê.
- O `.jar` do `flight-ops-service` (commit `39aa3c3`) não arranca sem uma correção no `pom.xml`, feita só numa cópia temporária (ver secção 10).

**A lembrar no orquestrador:** para repetir um comando, usar um `messageId` novo e o mesmo `sagaId`. Um `messageId` repetido é ignorado, sem resposta.

**gRPC:** o `flight-ops-service` só usa `CheckAirportOperational`, que a role `SERVICE` pode chamar. Os dois serviços têm o mesmo `airport_routes.proto`.

## 9. Pontos em aberto no código

- **Fila `hello-queue`** (`HelloProducer`, `HelloConsumer`): resto do P1. Nenhum outro serviço a usa, por isso é seguro remover, mas implica mexer no `AirportController` e no `RabbitMQConfig`. Mantém-se por agora. Com o broker em baixo, criar um aeroporto grava na BD e mesmo assim devolve erro.
- **OpenAPI:** gerado pelo springdoc em `/v3/api-docs`; o `v3` é a versão do OpenAPI, não da API. Não há um `openapi.yaml` no repositório.
- **Readiness inclui o RabbitMQ:** com o broker em baixo, todos os pods saem do Service e as leituras REST também param.
- **Duplicados em simultâneo:** dois comandos da mesma saga em paralelo com `messageId` diferentes dão uma só reserva, mas o segundo fica sem resposta.

- **Primeiro arranque com a BD vazia:** se duas réplicas criarem as tabelas ao mesmo tempo (`ddl-auto=update`), aparecem avisos `Error executing DDL`. As tabelas ficam criadas e o serviço arranca. Em produção usar-se-iam migrações (Flyway).

## 10. Pendências

`[PENDENTE — medir em execução real]`
- Saga completa com o `aircraft-service` real, depois de corrigido o formato do T3
- F3 com o `flight-ops-service` real: circuit breaker a abrir e sagas a terminar
- Capturas do Grafana e do Jaeger
- Pesquisa dos logs JSON no Loki, que não faz parte do ambiente local

`[PENDENTE — grupo]`
- **Formato do T3:** o `flight-ops-service` envia `scheduledDeparture` e `scheduledArrival`, e o `aircraft-service` exige `departureTimeUtc` e `arrivalTimeUtc`. Na resposta, um lê `commandType`, `approved` e `reason`, e o outro envia `step`, `status`, `reasonCode` e `reasonMessage`. Enquanto não coincidirem, a saga não passa do T3
- **Arranque do `flight-ops-service`:** no `pom.xml`, `jakarta.annotation-api` está como `optional` e fica fora do `.jar`, que falha com `NoClassDefFoundError`
- **Keycloak no `flight-ops-service`:** ainda valida tokens HS256 do P2 e reenvia-os por gRPC. Em modo `keycloak`, este serviço recusa-os (`UNAUTHENTICATED`)
- **mTLS no cliente gRPC do `flight-ops-service`:** falta carregar a CA comum e apresentar um certificado de cliente
- `sfo.t3.replies`: o `aircraft-service` declara-a sem argumentos e o `flight-ops-service` com DLX. No mesmo broker, o segundo a arrancar recebe `PRECONDITION_FAILED`. Os dois têm de usar a mesma declaração
- `sfo.t2.replies.dlq`: nenhum serviço declara uma fila para esta routing key, por isso as respostas que o `flight-ops-service` rejeitar perdem-se
- Keycloak: realm, *audience mapper*, roles, emissor dos tokens `SERVICE`
- CA comum e secret `airport-routes-tls` (os certificados e o realm do ambiente local são só de teste)
- `<ORG>` da imagem em `k8s/airport-routes/deployment.yaml`
- Atualizar o `docs/SECURITY.md` da raiz, que ainda descreve o P2

Decidido:
- O consumidor do Pact é o `flight-ops-service`, e o contrato dele está em `demo/src/test/resources/pacts/`
- A A3 está implementada no `flight-ops-service`
- `SERVICE` não lê rotas: não é necessário
- `MAINTENANCE_ENGINEER` não tem acesso a este serviço (confirmado pelo `aircraft-service`)

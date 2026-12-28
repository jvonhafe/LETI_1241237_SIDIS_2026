# airport-routes-service

Aeroportos, rotas e *slots* de partida do AISafe (SISDIS P3, Grupo 3). Expõe REST, gRPC e o passo **T2** da saga SFO.

| Porta | Protocolo | Para quê |
|---|---|---|
| 8091 | HTTPS | API REST (`/api/airports`, `/api/routes`), Swagger em `/swagger-ui.html` |
| 8081 | HTTP | Actuator: health, Prometheus |
| 9090 | gRPC | `AirportRoutesGrpcService` ([`.proto`](demo/src/main/proto/airport_routes.proto)) |

Mais documentação: [segurança](docs/SECURITY.md) · [decisões (ADR)](docs/adr) · [notas para o relatório](docs/P3_SERVICE_NOTES.md) · [Blue-Green](../k8s/airport-routes/blue-green/README.md)

## Correr localmente

Precisas de Java 17, RabbitMQ em `localhost:5672` e dos certificados de desenvolvimento (`scripts/generate-certs.ps1`, na raiz do repositório).
O `mvn` pode não estar no PATH. Em Git Bash, a partir de `airportRoutes-service/demo`:

```bash
MVN=$(ls ~/.m2/wrapper/dists/apache-maven-3.9.16-bin/*/*/bin/mvn | head -1)
"$MVN" -B package -DskipTests
java -Daisafe.security.mode=legacy -jar target/demo-0.0.1-SNAPSHOT.jar
```

`legacy` aceita os tokens do `auth-service`. Sem essa opção, o serviço só aceita tokens do Keycloak.

### Duas instâncias lado a lado

Cada instância abre três portas, e todas têm de ser diferentes. No IntelliJ, estas linhas vão em *VM options*:

```
-Dserver.port=8091 -Dmanagement.server.port=8081 -Dspring.grpc.server.port=9091 -Daisafe.security.mode=legacy
-Dserver.port=8092 -Dmanagement.server.port=8082 -Dspring.grpc.server.port=9092 -Daisafe.security.mode=legacy
```

O `aircraft-service` também usa a 8081. Para correr os dois, muda a porta de gestão, por exemplo `-Dmanagement.server.port=18081`.

As instâncias partilham a BD H2 `data/airport_routes_service`, relativa à pasta de arranque: arranca as duas da mesma pasta.

## Dados de demonstração

No arranque, o `DemoDataSeeder` insere o que faltar, sem alterar o que já existe. Desliga-se com `AISAFE_DEMO_SEED_ENABLED=false`.
É também a única forma de definir certificação, slots por hora e curfew: a API REST não os expõe.

| Rota | O que demonstra (aeronave `CAT_II`) |
|---|---|
| OPO → LIS | `APPROVED` de dia; `NIGHT_CURFEW_VIOLATION` entre as 23:00 e as 06:00 locais (R0) |
| FNC → LIS | `SLOT_UNAVAILABLE` ao 3.º voo na mesma hora (capacidade 2) |
| LIS → FAO | `AIRPORT_NOT_CERTIFIED` (Faro é `CAT_I`) |
| LIS → PDL | `AIRPORT_NOT_OPERATIONAL` (Ponta Delgada está `CLOSED`) |
| OPO → FNC | `ROUTE_INACTIVE` |

Para repor os dados, para o serviço e apaga `data/airport_routes_service.mv.db`.

## Variáveis de ambiente

| Variável | Omissão (dev) | Notas |
|---|---|---|
| `SERVER_PORT` / `MANAGEMENT_SERVER_PORT` / `GRPC_SERVER_PORT` | `8091` / `8081` / `9090` | |
| `SPRING_DATASOURCE_URL`, `_DRIVER`, `_USERNAME`, `_PASSWORD` | H2 em ficheiro | PostgreSQL em K8s |
| `SPRING_RABBITMQ_HOST`, `_PORT`, `_USERNAME`, `_PASSWORD` | `localhost:5672`, `guest` | `5671` com TLS |
| `SPRING_RABBITMQ_SSL_ENABLED` | `false` | |
| `SPRING_RABBITMQ_SSL_TRUST_STORE`, `_PASSWORD`, `_TYPE` | a truststore do serviço, `PKCS12` | CA que assinou o certificado do broker |
| `AISAFE_SECURITY_MODE` | `keycloak` | `legacy` só em dev |
| `AISAFE_AUTH_ISSUER_URI` | `http://localhost:8080/realms/aisafe` | igual ao `iss` dos tokens |
| `AISAFE_AUTH_JWK_SET_URI` | `<issuer>/protocol/openid-connect/certs` | |
| `AISAFE_AUTH_AUDIENCE` | `airport-routes-service` | tem de vir no `aud`; em K8s é `aisafe-api`, comum ao grupo |
| `AISAFE_JWT_SECRET`, `AISAFE_AUTH_URL`, `AISAFE_SVC_AIRPORTS_SECRET` | valores de dev | `auth-service` (transição) |
| `SERVER_SSL_KEYSTORE`, `AISAFE_TLS_TRUSTSTORE`, `AISAFE_KEYSTORE_PASSWORD` | certificados de dev | PKCS12, alias `aisafe`, a mesma password nos dois |
| `SERVER_SSL_CLIENT_AUTH` | `none` | `need` = mTLS no REST |
| `GRPC_TLS_ENABLED` / `GRPC_TLS_CLIENT_AUTH` | `false` / `REQUIRE` | `NONE`, `OPTIONAL` ou `REQUIRE` |
| `GRPC_REFLECTION_ENABLED` | `false` | para `grpcurl`; também exige token |
| `OTEL_EXPORTER_OTLP_ENDPOINT` / `OTEL_TRACES_EXPORT_ENABLED` | `http://localhost:4318/v1/traces` / `true` | URL completo; `false` sem coletor |
| `AISAFE_DEMO_SEED_ENABLED` | `true` | |

## Testes

```bash
"$MVN" -B test
```

Os testes com contexto Spring usam `@ActiveProfiles("test")`: H2 em memória, sem RabbitMQ, Keycloak nem coletor.

## Docker

Em Git Bash, na raiz do repositório:

```bash
docker build -t airport-routes-service airportRoutes-service/demo

MSYS_NO_PATHCONV=1 docker run --rm -p 8091:8091 -p 8081:8081 -p 9090:9090 \
  -v "$(pwd -W)/certs:/etc/aisafe/tls:ro" \
  -e SERVER_SSL_KEYSTORE=file:/etc/aisafe/tls/aisafe-keystore.p12 \
  -e AISAFE_TLS_TRUSTSTORE=file:/etc/aisafe/tls/aisafe-truststore.p12 \
  -e AISAFE_KEYSTORE_PASSWORD=changeit-dev \
  -e GRPC_TLS_ENABLED=true \
  -e SPRING_RABBITMQ_HOST=host.docker.internal \
  -e AISAFE_SECURITY_MODE=legacy \
  airport-routes-service
```

A imagem não leva certificados. Com `GRPC_TLS_ENABLED=true`, o cliente gRPC tem de apresentar um certificado.

## Kubernetes local

Cria um cluster k3s dentro do Docker, com PostgreSQL, RabbitMQ em TLS, Keycloak, Prometheus, Grafana e Jaeger, e instala lá o serviço com os manifests de `k8s/airport-routes/`.
Precisa de Docker, Java 17 e cerca de 5 GB de RAM livres. Em Git Bash, em `k8s/airport-routes/local`:

```bash
./up.sh             # cria tudo
./load.sh hpa 120   # carga de 4 min; resultado: kubectl logs -f job/load
./t2.sh slots       # 30 reservas para 2 slots
./t2.sh f3          # serviço em baixo durante 2 min
./bluegreen.sh      # troca Blue-Green sob carga
./down.sh           # apaga o cluster
```

Antes de usar `kubectl`, corre `source env.sh`. O teu `~/.kube/config` não é alterado. As passwords e os certificados de teste são gerados em `certs/`, que o Git ignora.
Depois do `bluegreen.sh`, o serviço corre no Deployment `airport-routes-service-blue`. Para repetir os outros testes, recomeça com `./down.sh` e `./up.sh`.

Grafana: `http://localhost:30300/d/airport-routes` · Jaeger: `http://localhost:30686` · Prometheus: `http://localhost:30909` · RabbitMQ: `http://localhost:31672`

## Operar a DLQ dos comandos T2

Um comando vai para `sfo.t2.commands.dlq` à **primeira** exceção, porque o serviço não repete a tentativa: payload inválido, BD em baixo ou erro inesperado.
Uma rejeição de negócio (ex.: curfew) não é um erro: responde `REJECTED` e não vai para a DLQ.

1. **Ver.** RabbitMQ UI (`http://localhost:15672`) → *Queues* → `sfo.t2.commands.dlq` → *Get messages*, com *Ack mode: Nack message requeue true* para não a consumir. Copia o payload e as propriedades.
2. **Diagnosticar.** No header `x-death`, `queue` diz a fila de origem e `routing-keys` diz se era `sfo.t2.reserve` ou `sfo.t2.release`. Procura o `sagaId` nos logs, onde é um campo JSON.
3. **Corrigir** a causa. Se o payload estava errado, corrige-o também.
4. **Reenviar.** *Exchanges* → `aisafe.saga.exchange` → *Publish message*, com a routing key original, a propriedade `content_type=application/json` e **um `messageId` novo, com o mesmo `sagaId`**.
5. **Confirmar** a resposta em `sfo.t2.replies` e só depois retirar a mensagem da DLQ (*Get messages* com *Ack*).

**Porquê um `messageId` novo?** Se o comando original chegou a ser gravado e só a resposta falhou, um `messageId` repetido é ignorado sem resposta. Com um novo, o serviço vê que a saga já tem slot e volta a responder `APPROVED`, sem reservar outro.

Para muitas mensagens com payload correto, o plugin Shovel move-as em bloco, mas mantém o `messageId`: só serve se a transação original falhou.

## Contrato do T2 com o flight-ops-service (Pact, D1)

### Comandos

Exchange `aisafe.saga.exchange` (*topic*). Exemplos com os campos que o `flight-ops-service` envia:

```json
{"sagaId":"…","messageId":"…","originIata":"OPO","destinationIata":"LIS","scheduledDeparture":"2026-12-29T14:30:00Z","aircraftCategory":"CAT_II"}
{"sagaId":"…","messageId":"…","originIata":"OPO","scheduledDeparture":"2026-12-29T14:30:00Z"}
```

| Comando | Routing key | Obrigatório | Opcional |
|---|---|---|---|
| Reservar | `sfo.t2.reserve` | `messageId`, `sagaId`, `aircraftCategory`, data (`scheduledDeparture` ou `departureTimeUtc`) e rota (`originIata` + `destinationIata`, ou `routeId`) | `flightReference` |
| Libertar | `sfo.t2.release` | `messageId`, `sagaId` | os restantes campos são ignorados: o slot encontra-se pelo `sagaId` |

- Se vierem `routeId` e os IATA, conta o `routeId`. Pelos IATA, uma rota `ACTIVE` tem prioridade sobre as desativadas.
- Rota inexistente ou IATA inválido responde `ROUTE_NOT_FOUND`. Só vai para a DLQ um comando sem algum dos campos obrigatórios.
- Sem `flightReference`, a coluna `flight_reference` guarda o `sagaId`.

### Respostas

Routing key `sfo.t2.reply`, fila `sfo.t2.replies`. Exemplo real:

```json
{"messageId":"be1cb7c5-476b-4b50-8dd9-dad2fb3fb879","sagaId":"saga-r0","commandMessageId":"m2","step":"T2_RESERVE",
 "status":"REJECTED","reasonCode":"NIGHT_CURFEW_VIOLATION",
 "reasonMessage":"Departure time falls within the night curfew of OPO.","originIata":"OPO","destinationIata":"LIS",
 "slotHourUtc":"2026-12-29T02:00:00Z","reservationId":null,"occurredAt":"2026-12-27T17:54:08.323Z","approved":false,
 "commandType":"T2_RESERVE","reason":"NIGHT_CURFEW_VIOLATION: Departure time falls within the night curfew of OPO."}
```

- O `flight-ops-service` lê `commandType` (igual a `step`), `approved` (`true` em `APPROVED` e `RELEASED`) e `reason` (`null` em sucesso; em rejeição, código e mensagem).
- `occurredAt` tem sempre 3 casas decimais e `Z`, mesmo quando são `000`.
- Os campos sem valor vão com `null`. `destinationIata` é `null` no `T2_RELEASE` e quando a saga já tinha slot; os dois IATA são `null` em `ROUTE_NOT_FOUND`.
- O header `__TypeId__` é `com.aisafe.messaging.saga.RouteAndSlotReply`. O consumidor deve declarar o seu próprio tipo no parâmetro do `@RabbitListener`.

### Pact

`demo/src/test/resources/pacts/flight-ops-service-airportRoutes-service.json` é o contrato gerado pelo `T2ReplyPactConsumerTest` do `flight-ops-service`. **Não se edita à mão.** Para o atualizar, corre esse teste e copia o ficheiro de `target/pacts/`:

```bash
"$MVN" -B test -Dtest=T2ReplyPactConsumerTest -Dpact_do_not_track=true   # numa cópia do flight-ops-service
```

O contrato cobre a reserva aprovada e a rejeitada, mas só verifica o tipo de `approved`, não o valor. Os valores exatos e o `T2_RELEASE` estão no `SfoT2FlightOpsFormatTest`.

### Broker já usado: apagar primeiro a exchange e a fila antigas

Antes desta versão, `aisafe.saga.exchange` era *direct* e `sfo.t2.replies` não tinha argumentos. O RabbitMQ não altera o que já existe: recusa a nova declaração com `PRECONDITION_FAILED`. Num broker novo não é preciso fazer nada.

1. Para o `airport-routes`, o `flight-ops` e o `aircraft`.
2. Confirma que `sfo.t2.replies` está vazia: **as mensagens por ler perdem-se.**
3. Na UI (`http://localhost:15672`), apaga a fila `sfo.t2.replies` (*Queues* → *Delete*) e a exchange `aisafe.saga.exchange` (*Exchanges* → *Delete*).
4. Arranca os serviços: cada um volta a declarar a exchange, as suas filas e as ligações entre elas.

As filas de comandos e a DLQ não mudaram, por isso não se apagam.

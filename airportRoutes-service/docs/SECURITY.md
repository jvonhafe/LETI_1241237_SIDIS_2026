# Segurança — airport-routes-service (P3)

Substitui, para este serviço, o que o `docs/SECURITY.md` da raiz descreve (segurança do P2).

## 1. Autenticação

`AISAFE_SECURITY_MODE` escolhe quem emite os tokens. A validação é a mesma para REST e gRPC.

| Modo | Emissor | O que é validado |
|---|---|---|
| `keycloak` (omissão) | Keycloak, RS256 | assinatura (JWKS), `iss`, `aud` e `exp` |
| `legacy` | `auth-service`, HS256 | assinatura (segredo partilhado) e `exp` |

- `legacy` existe só para desenvolvimento local, enquanto o grupo não tem o Keycloak. **Não usar em K8s.**
- Um valor desconhecido impede o arranque.
- No modo `keycloak`, as roles vêm de `realm_access.roles`. Só são aceites `ADMIN`, `FLIGHT_PLANNER`, `MAINTENANCE_ENGINEER`, `AUDITOR` e `SERVICE`; as roles do P2 são ignoradas.
- O Keycloak precisa de um *audience mapper* que ponha `airport-routes-service` no `aud`. Sem ele, todos os pedidos dão 401.

## 2. Autorização

As regras estão em [`AccessRules.java`](../demo/src/main/java/com/aisafe/config/AccessRules.java) e aplicam-se com `@PreAuthorize`, tanto no REST como no gRPC.

| Operação | `ADMIN` | `FLIGHT_PLANNER` | `AUDITOR` | `SERVICE` | `MAINTENANCE_ENGINEER` | Só em `legacy` |
|---|:-:|:-:|:-:|:-:|:-:|---|
| Ler aeroportos: GET e `CheckAirportOperational` | ✓ | ✓ | ✓ | ✓ | – | `ATCC`, `BACKOFFICE` |
| Estatísticas de aeroportos | ✓ | – | ✓ | – | – | `BACKOFFICE` |
| Criar e alterar aeroportos | ✓ | – | – | – | – | `BACKOFFICE` |
| Ler rotas: GET e `GetRouteDetails` | ✓ | ✓ | ✓ | – | – | `ATCC` |
| Criar rotas | ✓ | ✓ | – | – | – | `ATCC` |
| Alterar e desativar rotas | ✓ | ✓ | – | – | – | `ATCC`, `BACKOFFICE` |

O `SecurityConfig` tem uma segunda barreira: POST, PUT, PATCH e DELETE são recusados a `AUDITOR`, `SERVICE` e `MAINTENANCE_ENGINEER`, mesmo que falte um `@PreAuthorize`.

| Situação | REST | gRPC |
|---|---|---|
| Sem token, ou token inválido ou expirado | 401 | `UNAUTHENTICATED` |
| Role sem permissão | 403 | `PERMISSION_DENIED` |
| Chaves do Keycloak inacessíveis | erro 5xx | `UNAVAILABLE` |

### Em aberto: `SERVICE` pode ler rotas?

Hoje não. Se o `flight-ops-service` chamar `GetRouteDetails` com um token `SERVICE`, recebe `PERMISSION_DENIED`. A decisão é do grupo.
Para permitir, muda-se a constante `READ_ROUTES` em `AccessRules.java`:

```java
public static final String READ_ROUTES = "hasAnyRole('ADMIN', 'FLIGHT_PLANNER', 'AUDITOR', 'SERVICE', 'ATCC')";
```

Isto abre também os GET de `/api/routes`. Para abrir só o gRPC, cria-se uma constante própria para o `AirportRoutesGrpcEndpoint`.
Nos dois casos, há que atualizar as linhas `SERVICE` do `AirportRoutesGrpcTest`; no primeiro, também as do `RbacSecurityTest`.

## 3. Dados em trânsito

| Canal | Dev | K8s (ConfigMap) |
|---|---|---|
| REST 8091 | HTTPS | HTTPS com mTLS (`SERVER_SSL_CLIENT_AUTH=need`) |
| gRPC 9090 | sem TLS | mTLS (`GRPC_TLS_ENABLED=true`, `GRPC_TLS_CLIENT_AUTH=REQUIRE`) |
| RabbitMQ | 5672 sem TLS | 5671 com TLS; valida o certificado e o *hostname* do broker |
| Actuator 8081 | HTTP | HTTP, só dentro do cluster |

- REST, gRPC e, por omissão, RabbitMQ usam a mesma keystore e truststore. Em K8s vêm do secret `airport-routes-tls`, com `keystore.p12` (alias `aisafe`) e `truststore.p12`.
- O certificado do broker tem de incluir o nome `rabbitmq` no SAN, e o deste serviço o nome `airport-routes-service`.
- O REST só aceita certificados de cliente assinados por uma CA da truststore (`server.ssl.trust-store`).
- Com `need`, um browser ou o Postman só acede ao REST se apresentar um certificado.
- Ao RabbitMQ, este serviço autentica-se por utilizador e password, não por certificado.
- Os `.p12` não vão para o Git nem para a imagem Docker.

## 4. Actuator (porta 8081)

`health`, `info` e `prometheus` não pedem token, por causa das probes e do Prometheus. `metrics` e a página índice exigem `ADMIN` ou `AUDITOR`.
Os restantes endpoints não estão expostos.

## 5. Auditoria

Cada pedido REST e cada chamada gRPC gera uma linha no logger `AUDIT`, incluindo os recusados. Vai para a consola e para `logs/audit-airport-routes-service.log` (rotação de 10 MB ou diária, 30 dias).
Pedidos ao Swagger e ao Actuator não são auditados.

REST:
```json
{"timestamp":"2026-12-26T12:04:54.1701458Z","message":"service=airport-routes-service action=HTTP actor=atcc_user role=ROLE_ATCC method=GET path=/api/routes/active/sorted status=200 outcome=SUCCESS ip=0:0:0:0:0:0:0:1 durationMs=147","logger":"AUDIT","thread":"https-jsse-nio-18091-exec-5","level":"INFO","traceId":"7dcf7cce901221dd430dd3a0ed1e9fa9","spanId":"a2769c873a2ace15","service":"airport-routes-service"}
```
gRPC:
```json
{"timestamp":"2026-12-26T12:06:11.2759868Z","message":"service=airport-routes-service action=GRPC actor=user-MAINTENANCE_ENGINEER role=ROLE_MAINTENANCE_ENGINEER method=GetRouteDetails path=/aisafe.airportroutes.v1.AirportRoutesGrpcService/GetRouteDetails status=PERMISSION_DENIED outcome=DENIED ip=127.0.0.1 durationMs=2","logger":"AUDIT","thread":"grpc-default-executor-0","level":"INFO","traceId":"4bf92f3577b34da6a3ce929d0e0e4736","spanId":"757952baba70982d","service":"airport-routes-service"}
```

- `outcome`: `SUCCESS`, `DENIED` (sem token ou sem permissão), `REJECTED` (outros erros do cliente) ou `ERROR`.
- `actor` é o `preferred_username` do Keycloak ou, na falta dele, o `sub`.
- Nunca se registam tokens, corpos nem *query strings*. Quebras de linha e aspas são removidas, contra *log injection*.
- O `traceId` liga a linha ao trace no Jaeger. Os comandos T2 não têm um utilizador associado: rastreiam-se pelo `sagaId` nos logs normais.

## 6. Limitações conhecidas

- O modo `legacy` tem um segredo de desenvolvimento público no repositório.
- O `ServiceTokenProvider` ainda pede tokens ao `auth-service`. Hoje nenhum código o usa para chamar outros serviços.
- Keycloak, mTLS e RabbitMQ em TLS foram testados num cluster local, com uma CA e um realm de teste. Falta repetir com os do grupo.

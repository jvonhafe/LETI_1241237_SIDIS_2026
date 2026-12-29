# AISafe — Segurança (Assignment 3, grupo 3DB-G03)

> Documento escrito com ajuda do Claude (Anthropic); o desenho foi revisto e testado por mim.
> Substitui a versão do Assignment 1/2 (JWT HS256 emitido pelo `auth-service`, retirado — ver [ADR-001](adr/ADR-001-retire-auth-service-keycloak.md)).

## 1. Visão geral

| Camada | Mecanismo | Onde está |
| :--- | :--- | :--- |
| Identidade de utilizadores e serviços | **Keycloak** (realm `aisafe`), OAuth2/OIDC | `k8s/keycloak/aisafe-realm.json`, `k8s/keycloak/keycloak.yaml` |
| Autenticação nos serviços | **OAuth2 Resource Server**: valida localmente assinatura (JWKS), `iss`, `aud=aisafe-api` e `exp` | `SecurityConfig` de cada serviço |
| Autorização | **RBAC** com `@PreAuthorize` sobre `realm_access.roles` (`ADMIN`, `FLIGHT_PLANNER`, `MAINTENANCE_ENGINEER`, `AUDITOR`, `SERVICE`) | [SECURITY_MATRIX.md](SECURITY_MATRIX.md) |
| Cifra em trânsito | **TLS** em todas as ligações; **mTLS** entre serviços (REST e gRPC); **AMQPS** (5671) no RabbitMQ | `k8s/pki/generate-pki.sh` |
| PKI | **CA privada** (RSA 4096, assinatura **SHA-256**) e um certificado por serviço (SAN, `serverAuth`+`clientAuth`) | `k8s/pki/generate-pki.sh` |
| Segredos | **Kubernetes Secrets** criados em tempo de deploy; nenhum segredo, chave ou certificado no Git | `k8s/pki/create-k8s-secrets.sh` |
| Auditoria | Cada pedido autenticado é registado (ator, role, método, caminho, estado HTTP e resultado); o `sub` do utilizador fica nos eventos do Event Store e no estado da Saga | `AuditLoggingFilter`, `AircraftStoredEvent.principal` |

## 2. Autenticação

**Utilizador → serviço (fronteira externa).** O cliente obtém um JWT no Keycloak (`/realms/aisafe/protocol/openid-connect/token`) e envia-o em `Authorization: Bearer`. O serviço valida o token localmente (sem chamar o Keycloak em cada pedido). Sem token ou com token inválido/expirado/com audience errada → `401`; role insuficiente → `403`.

**Serviço → serviço.** Cada serviço tem um *client* confidencial no Keycloak com *service account* e a role `SERVICE` (OAuth2 **Client Credentials**). O token é pedido ao Keycloak, guardado em cache e renovado 30 s antes de expirar (`ServiceTokenProvider`). As chamadas REST/gRPC vão por **mTLS** e levam esse token.

Os diagramas de sequência e a decisão *token do utilizador vs token de serviço* estão em [SECURITY_MATRIX.md](SECURITY_MATRIX.md), secções 4 e 5.

**Porquê não propagar o token do utilizador nas chamadas internas?** As Sagas são assíncronas (RabbitMQ): o JWT do utilizador pode expirar antes de um *retry* ou de uma compensação; um serviço comprometido herdaria todos os privilégios do utilizador. Com Client Credentials o serviço só pode o que a role `SERVICE` permite. A responsabilização (*accountability*) mantém-se: o `sub` do utilizador original é registado no estado da Saga e nos eventos.

## 3. Autorização (RBAC)

A matriz completa (role × endpoint dos três serviços) está em [SECURITY_MATRIX.md](SECURITY_MATRIX.md). Princípios: menor privilégio; `AUDITOR` só leitura (incluindo histórico de eventos e consultas temporais); `SERVICE` apenas para endpoints internos e gRPC; o `auth-service` legado e as roles antigas do Assignment 2 foram removidos (mapeamento na secção 6 da matriz).

## 4. Cifra em trânsito e PKI

- **CA privada** gerada por `k8s/pki/generate-pki.sh`, assinada com **`sha256WithRSAEncryption`** (o script aborta se algum certificado sair com outro algoritmo). Algoritmos fracos (MD5, SHA-1) não são aceites.
- **Um certificado por serviço** com SAN (`<serviço>`, `<serviço>.<ns>.svc`, `*.svc.cluster.local`, `localhost`) e `extendedKeyUsage = serverAuth, clientAuth`.
- **mTLS** nos serviços Java (`server.ssl.client-auth=need` no cluster) e no gRPC `flight-ops → airportRoutes`. As sondas do Kubernetes usam a porta de gestão (sem mTLS), que só expõe `health` e métricas.
- **RabbitMQ** em AMQPS (5671); `ssl_options.verify = verify_peer`: se um cliente apresentar certificado, tem de ser assinado pela nossa CA.
- Cada serviço usa **keystore** (`keystore.p12`, alias `aisafe`) e **truststore** (`truststore.p12`) montados em `/etc/aisafe/tls` a partir do Secret `<serviço>-tls`.

## 5. Gestão de segredos

Criados por `k8s/pki/create-k8s-secrets.sh` a partir de valores aleatórios (`certs/secrets.env`, ignorado pelo Git): passwords das bases de dados, do RabbitMQ, dos utilizadores de teste e os `client_secret` dos serviços. O realm exportado usa *placeholders* `${AISAFE_*}` que o Keycloak substitui com as variáveis do Secret `keycloak-realm-env`. O repositório não contém `.p12`, `.pem`, `.key` nem passwords (o CI verifica a coleção Postman).

## 6. Limitações conhecidas (e porquê)

- Keycloak corre em modo `start-dev` com base de dados interna: suficiente para a demonstração; em produção usaria `start` com PostgreSQL e réplicas.
- O certificado de cliente no RabbitMQ é opcional (`fail_if_no_peer_cert=false`): a autenticação do cliente é feita por utilizador/password dedicado.
- Os Secrets do Kubernetes estão codificados em base64, não cifrados em repouso; em produção usaria cifragem do etcd ou um gestor externo (Vault/Sealed Secrets).
- Rotação: os certificados têm validade de 365 dias; a rotação faz-se voltando a correr o script e fazendo `rollout restart`.

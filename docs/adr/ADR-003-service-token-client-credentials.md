# ADR-003: Chamadas entre serviços com token de serviço (Client Credentials) em vez de propagar o token do utilizador

* **Estado:** Aceite
* **Data:** 2026-12-29
* **Grupo:** 3DB-G03 (AISafe — SIDIS Assignment 3)
* **Âmbito:** WP4 — Segurança (identidade entre serviços)

## 1. Contexto
O `flight-ops-service` orquestra a Saga SFO e fala com o `airport-routes-service` (gRPC/REST) e com o `aircraft-service` (AMQP). Há duas formas de identificar quem chama: **propagar o JWT do utilizador** ou usar um **token do próprio serviço** (OAuth2 Client Credentials).

## 2. Decisão
- Nas chamadas síncronas serviço-a-serviço, cada serviço obtém um token no Keycloak (`grant_type=client_credentials`, *client* confidencial com *service account* e role `SERVICE`), guarda-o em cache e renova-o 30 s antes de expirar (`ServiceTokenProvider`). A chamada vai por mTLS.
- O token do utilizador só é usado na fronteira externa. O `sub` do utilizador que iniciou a Saga fica registado no estado da Saga e nos eventos do *Event Store*, por isso a responsabilização (*accountability*) não se perde.
- O `client_secret` de cada serviço vem de um Kubernetes Secret; o realm exportado usa *placeholders* (`${AISAFE_*_SVC_SECRET}`).

## 3. Alternativas rejeitadas
* **Propagar o token do utilizador:** mantém o `sub` original em cada salto, mas (a) as Sagas são assíncronas e o token pode **expirar** antes de um *retry* ou de uma compensação; (b) um serviço comprometido **herdaria todos os privilégios** do utilizador; (c) obrigaria todos os serviços a aceitar roles de utilizador em endpoints internos.
* **Segredo partilhado (HS256) entre serviços:** era o modelo do Assignment 2; quem tiver o segredo pode emitir tokens.

## 4. Consequências
* **Positivas:** menor privilégio (a role `SERVICE` só dá acesso a endpoints internos), tokens sempre frescos em fluxos longos, rotação independente por serviço.
* **Negativas:** o serviço passa a depender da disponibilidade do Keycloak para obter o token (mitigado com cache); o utilizador original tem de ser registado explicitamente nos eventos/estado em vez de vir no token.

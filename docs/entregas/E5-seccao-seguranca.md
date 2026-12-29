# Segurança (WP4) — secção para o relatório E5

> Escrita com ajuda do Claude (Anthropic); revista e verificada contra o código e os testes. Figuras: diagramas Mermaid de `docs/SECURITY_MATRIX.md` (secção 4). Tabelas: matriz completa em `docs/SECURITY_MATRIX.md` (secção 2).

## 1. Requisitos e como são cumpridos

| Requisito do enunciado | Solução | Evidência |
| :--- | :--- | :--- |
| JWT válido em todos os endpoints externos | Keycloak (realm `aisafe`); os 3 serviços são *Resource Servers* e validam assinatura (JWKS), `iss`, `aud=aisafe-api` e `exp` | Coleção Postman: pasta 1 (401 sem token/token inválido) |
| Roles ADMIN, FLIGHT_PLANNER, MAINTENANCE_ENGINEER, AUDITOR, SERVICE | Realm exportado em `k8s/keycloak/aisafe-realm.json` (sem segredos); RBAC com `@PreAuthorize` | Matriz role × endpoint; Postman: pasta 2 (403/2xx por role) |
| TLS e mTLS entre serviços | CA privada SHA-256 (ADR-002); `client-auth=need` nos serviços e no gRPC | `k8s/pki/generate-pki.sh`; ConfigMaps |
| TLS no *message broker* | RabbitMQ em AMQPS 5671 (ADR-004) | `k8s/infra/rabbitmq.yaml` |
| Sem credenciais, chaves ou certificados no Git | Secrets criados no deploy (`create-k8s-secrets.sh`); `certs/` ignorado; a CI verifica a coleção Postman | `.gitignore`, `.github/workflows/ci-cd.yaml` |
| Identidade entre serviços | Client Credentials, role `SERVICE` (ADR-003) | `ServiceTokenProvider` |
| Responsabilização (Q3) | O `sub` do utilizador fica no estado da Saga e nos eventos do *Event Store*; registo de auditoria por pedido | `AuditLoggingFilter`, `AircraftStoredEvent.principal` |

## 2. Arquitetura de segurança
O Keycloak é a única autoridade de identidade (ADR-001: o `auth-service` do Assignment 2, com segredo HS256 partilhado, foi retirado). Um utilizador obtém um JWT no Keycloak e apresenta-o ao serviço; este valida-o **localmente**, sem chamar o Keycloak em cada pedido. Dentro do sistema, cada serviço identifica-se com o seu próprio token (Client Credentials) sobre uma ligação mTLS; o certificado identifica o *serviço*, o token identifica o *papel*.

## 3. Token do utilizador vs token de serviço
Propagar o token do utilizador preserva o `sub` em cada salto, mas as Sagas são assíncronas (o token pode expirar antes de um *retry* ou de uma compensação) e um serviço comprometido herdaria todos os privilégios do utilizador. Optámos por tokens de serviço com a role `SERVICE`, que só dá acesso a endpoints internos, e por registar o `sub` do utilizador no estado da Saga e nos eventos, mantendo a responsabilização. Tabela comparativa em `SECURITY_MATRIX.md` (secção 5).

## 4. Ameaças consideradas
| Ameaça | Mitigação |
| :--- | :--- |
| Falsificação de tokens | RS256 com chaves públicas via JWKS; validação de `iss`, `aud` e `exp` |
| Escalada de privilégios entre serviços | Role `SERVICE` mínima; tokens de serviço não servem em endpoints de utilizador |
| Interceção/alteração de comandos da Saga | TLS em todas as ligações, incluindo AMQPS |
| Serviço não autorizado na rede interna | mTLS com CA privada |
| Fuga de segredos via Git | Secrets no cluster; CI bloqueia segredos na coleção Postman |
| Reutilização de um token roubado | Tokens de curta duração; **limitação:** não há revogação imediata |

## 5. Limitações assumidas
Keycloak em `start-dev` (sem base de dados externa), Secrets Kubernetes sem cifra em repouso, certificado de cliente opcional no RabbitMQ e rotação manual de certificados (ver `docs/SECURITY.md`, secção 6).

## 6. Evidências a anexar ao relatório
(1) Captura da pasta 0 do Postman com 25/25 testes a verde; (2) saída do `generate-pki.sh` com `sha256WithRSAEncryption`; (3) captura da CI verde; (4) `kubectl -n aisafe get pods` após o deploy; (5) execução do Newman contra o cluster.

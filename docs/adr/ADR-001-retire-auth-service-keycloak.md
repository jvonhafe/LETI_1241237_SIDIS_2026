# ADR-001: Reforma do `auth-service` legado e adoção do Keycloak (OAuth2 / OIDC)

* **Estado:** Aceite
* **Data:** 2026-12-27
* **Grupo:** 3DB-G03 (AISafe — SIDIS Assignment 3)
* **Âmbito:** WP4 — Segurança, Autenticação e Autorização

---

## 1. Contexto

No Assignment 2, a autenticação e emissão de tokens JWT eram geridas por um microsserviço próprio (`auth-service`). Com a evolução da arquitetura no Assignment 3 (WP4), passaram a ser exigidos:
* Um **OAuth2 Authorization Server** completo, com suporte a *realm* versionável, *audience mappers* (`aud=aisafe-api`) e publicação de chaves públicas via JWKS para validação local nos *Resource Servers*.
* **OAuth2 Client Credentials** com *service accounts* para chamadas internas serviço-a-serviço (`flight-ops-service`, `aircraft-service`, `airportRoutes-service`).
* Gestão centralizada de roles (`ADMIN`, `FLIGHT_PLANNER`, `MAINTENANCE_ENGINEER`, `AUDITOR`, `SERVICE`) sem segredos *hardcoded* no repositório.
* Redução da superfície de ataque e do custo de manutenção de código criptográfico próprio.

---

## 2. Decisão

1. **Retirar o `auth-service` do pipeline de CI/CD e do deploy em Kubernetes.** O diretório permanece no repositório apenas como histórico/referência do Assignment 2 (não é compilado nem empacotado em imagem Docker na pipeline `.github/workflows/ci-cd.yaml`).
2. **Adotar o Keycloak** (`realm: aisafe`, exportado em `k8s/keycloak/aisafe-realm.json` sem passwords nem segredos reais) como *OAuth2 Authorization Server* e *Identity Provider* único.
3. **Configurar os 3 microsserviços ativos como *OAuth2 Resource Servers***, validando localmente assinatura (JWKS), `iss`, `aud` (`aisafe-api`) e expiração (`exp` / `nbf`).
4. **Consolidar as roles legadas** nas 5 roles obrigatórias do WP4:

| Role Legada (Assignment 2) | Role Keycloak (Assignment 3) |
| :--- | :--- |
| `ATCC` | `FLIGHT_PLANNER` |
| `BACKOFFICE` | `ADMIN` |
| `MAINTENANCE_TECH`, `MAINTENANCE_SUPERVISOR` | `MAINTENANCE_ENGINEER` |
| *(nova)* | `AUDITOR` |
| `SERVICE` | `SERVICE` |

---

## 3. Consequências

### Positivas
* **Conformidade com standards:** suporte nativo a OAuth2/OIDC, JWKS e rotação de chaves sem código customizado.
* **Menor risco de segurança:** eliminação de código próprio de gestão de passwords/JWT e separação clara entre utilizadores humanos e *service accounts*.
* **Reprodutibilidade:** o *realm* é importado automaticamente no arranque do pod do Keycloak via ConfigMap (`keycloak-realm`), com segredos injetados por Kubernetes Secrets.

### Negativas / Trade-offs
* **Consumo de recursos:** o Keycloak consome mais memória/CPU no cluster local do que o `auth-service` minimalista anterior.
* **Adaptação necessária:** os *Resource Servers* e a coleção Postman (`docs/aisafe-security.postman_collection.json`) têm de ser atualizados para apontar para o endpoint `/token` do Keycloak e usar os novos nomes de roles.

---

## 4. Referências
* Export do Realm: `k8s/keycloak/aisafe-realm.json`
* Manifest do Keycloak: `k8s/keycloak/keycloak.yaml`
* Matriz de Acessos e Fluxos: `docs/SECURITY_MATRIX.md`
* Pipeline CI/CD: `.github/workflows/ci-cd.yaml`
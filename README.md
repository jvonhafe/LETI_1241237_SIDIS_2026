# AISafe — Flight Management System (SIDIS 2026, grupo 3DB-G03)

Sistema distribuído de gestão de voos: `aircraft-service` (Event Sourcing), `airport-routes-service` (REST + gRPC) e `flight-ops-service` (orquestrador da Saga SFO), sobre RabbitMQ, PostgreSQL e Keycloak, em Kubernetes.

| Componente | Porta (HTTPS) | Documentação |
| :--- | :--- | :--- |
| `aircraft-service` | 8081 (gestão 18081) | `aircraft-service/docs/architecture.md` |
| `airport-routes-service` | 8091 (gestão 8081, gRPC 9090) | `airportRoutes-service/README.md`, `airportRoutes-service/docs/adr/` |
| `flight-ops-service` | 8083 (gestão 18083) | `flight-ops-service/docs/` |
| Keycloak (realm `aisafe`), RabbitMQ (AMQPS 5671), PostgreSQL ×3, Jaeger | — | `k8s/keycloak/`, `k8s/infra/` |

Segurança: [docs/SECURITY.md](docs/SECURITY.md) · [docs/SECURITY_MATRIX.md](docs/SECURITY_MATRIX.md) · [ADR-001 (retirada do `auth-service`)](docs/adr/ADR-001-retire-auth-service-keycloak.md).

---

## 1. Pré-requisitos

- Git Bash (Windows) ou Linux/macOS, com `bash`, `openssl` e `keytool` (JDK 17) no `PATH`
- Docker e `kubectl`
- Um cluster Kubernetes com classe de armazenamento por omissão: Docker Desktop → Settings → Kubernetes → Enable, ou `kind create cluster --name aisafe`

kubectl config current-context     # tem de indicar o cluster pretendido
kubectl get nodes                  # tem de estar Ready

---

## 2. Deploy do zero

git clone https://github.com/jvonhafe/LETI_1241237_SIDIS_2026.git
cd LETI_1241237_SIDIS_2026
bash scripts/deploy.sh             # namespace por omissão: aisafe

O script executa, por ordem:
1. **PKI** (`k8s/pki/generate-pki.sh`): CA privada assinada com SHA-256 e um certificado por serviço (em `certs/`, fora do Git).
2. **Secrets e ConfigMaps** (`k8s/pki/create-k8s-secrets.sh`): `*-tls`, `keycloak-admin`, `keycloak-realm-env`, `rabbitmq-secret` e `<serviço>-secret` (valores aleatórios em `certs/secrets.env`; nenhum segredo no repositório).
3. **Infraestrutura:** PostgreSQL de cada serviço, RabbitMQ com TLS, Jaeger e Keycloak (importa `k8s/keycloak/aisafe-realm.json`).
4. **Microsserviços** (`k8s/<serviço>/`: ConfigMap, Deployment com 2 réplicas, Service e HPA).

As imagens vêm do GitHub Container Registry (`ghcr.io/jvonhafe/leti_1241237_sidis_2026/<serviço>:latest`, publicadas pela CI e com visibilidade pública).
Alternativa sem registry (cluster local): `docker build -t <imagem do deployment> <pasta do serviço>` (`airport-routes`: `airportRoutes-service/demo`) e, em `kind`, `kind load docker-image <imagem> --name aisafe`.

Verificação:
kubectl -n aisafe get pods                       # tudo Running/Ready
kubectl -n aisafe get hpa

---

## 3. Aceder aos serviços

kubectl -n aisafe port-forward svc/keycloak 8443:8443 &
kubectl -n aisafe port-forward svc/aircraft-service 8081:8081 &
kubectl -n aisafe port-forward svc/flight-ops-service 8083:8083 &
kubectl -n aisafe port-forward svc/airport-routes-service 8091:8091 &
kubectl -n aisafe port-forward svc/jaeger 16686:16686 &        # traces (opcional)

Os serviços exigem mTLS (`client-auth=need`): use o certificado de cliente `certs/test-client.crt` + `certs/test-client.key` (e `certs/ca.crt`). Exemplo:

. certs/secrets.env
TOKEN=$(curl -sk https://localhost:8443/realms/aisafe/protocol/openid-connect/token \
-d grant_type=password -d client_id=aisafe-postman -d username=planner -d password="$PLANNER_PASSWORD" \
| sed -E 's/.*"access_token":"([^"]+)".*/\1/')
curl --cacert certs/ca.crt -k --cert certs/test-client.crt --key certs/test-client.key \
-H "Authorization: Bearer $TOKEN" https://localhost:8083/api/v3/flights

Utilizadores de teste (realm `aisafe`): `admin` (`ADMIN`), `planner` (`FLIGHT_PLANNER`), `engineer` (`MAINTENANCE_ENGINEER`), `auditor` (`AUDITOR`); passwords em `certs/secrets.env`. Contas de serviço: clients `aircraft-service`, `airport-routes-service`, `flight-ops-service` (role `SERVICE`, Client Credentials).

---

## 4. Testes de API (Postman / Newman)

Coleção: `docs/aisafe-security.postman_collection.json`; ambiente: `docs/aisafe-security.postman_environment.json` (passwords vazias — nunca no Git).

- **Postman:** importar ambos, preencher `pwd_admin`, `pwd_planner`, `pwd_engineer`, `pwd_auditor` e `svc_secret_flightops` com os valores de `certs/secrets.env` (`ADMIN_PASSWORD`, `PLANNER_PASSWORD`, `ENGINEER_PASSWORD`, `AUDITOR_PASSWORD`, `SVC_FLIGHTOPS_SECRET`), desligar *SSL certificate verification* e adicionar o certificado de cliente (`Settings → Certificates`) para `localhost`. Executar as pastas por ordem (`0 → 1 → 2`).
- **Newman:**
  . certs/secrets.env
  npx newman run docs/aisafe-security.postman_collection.json \
  -e docs/aisafe-security.postman_environment.json \
  --env-var pwd_admin="$ADMIN_PASSWORD" --env-var pwd_planner="$PLANNER_PASSWORD" \
  --env-var pwd_engineer="$ENGINEER_PASSWORD" --env-var pwd_auditor="$AUDITOR_PASSWORD" \
  --env-var svc_secret_flightops="$SVC_FLIGHTOPS_SECRET" \
  --insecure --ssl-client-cert certs/test-client.crt --ssl-client-key certs/test-client.key

A coleção verifica: obtenção de tokens no Keycloak (`aud=aisafe-api`, `iss`, role), `401` sem token / token inválido e `403`/`2xx` por role nos três serviços (conforme a matriz).

---

## 5. Integração contínua (GitHub Actions)

`.github/workflows/ci-cd.yaml`: build + testes unitários + testes de contrato Pact dos 3 serviços (`mvn verify`, com PKI de teste gerada no runner), validação da coleção Postman (JSON válido e sem segredos), build e publicação das imagens no GHCR (`main` e tags `assignment3-*`) e validação offline dos manifests (`kubeconform`). O deploy automático a um cluster é opcional (`ENABLE_K8S_DEPLOY=true` + secret `KUBE_CONFIG`).

---

## 6. Limpeza

kubectl delete namespace aisafe     # remove tudo (incluindo os dados das bases de dados)
rm -rf certs                        # apaga a PKI e as passwords locais

---

## 7. Resolução de problemas

| Sintoma | Causa provável |
| :--- | :--- |
| `ImagePullBackOff` | Imagem ainda não publicada ou pacote GHCR privado (`GitHub → Packages → Change visibility → Public`) |
| Pod do Keycloak demora vários minutos | Arranque + importação do realm (`start-dev`); ver `kubectl -n aisafe logs deploy/keycloak` |
| `401` em todos os pedidos | `aud`/`iss` incorretos: o token tem de vir do realm `aisafe` e conter `aisafe-api`; o Keycloak anuncia sempre `https://keycloak:8443/realms/aisafe` |
| Falha de handshake TLS | Falta o certificado de cliente (`certs/test-client.*`) |
| `unable to get local issuer` / PKI | Apagar `certs/` e voltar a correr `bash scripts/deploy.sh` |

> Documentação de segurança e deploy escrita com ajuda do Claude (Anthropic); revista e testada pelo grupo.
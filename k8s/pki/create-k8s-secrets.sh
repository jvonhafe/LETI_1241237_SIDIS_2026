#!/usr/bin/env bash
# Cria TODOS os Secrets/ConfigMaps de que o AISafe precisa no cluster (nada disto vai para o Git).
# Uso (Git Bash/Linux, na raiz do repo, com kubectl apontado para o cluster):  bash k8s/pki/create-k8s-secrets.sh [namespace]
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*"
set -euo pipefail
NS="${1:-aisafe}"
cd "$(dirname "$0")/../.."
kubectl apply -f k8s/base/namespace.yaml

# 1) PKI (CA SHA-256 + certificados) e Secrets TLS: aircraft-service-tls, airport-routes-tls, flight-ops-service-tls,
#    test-client-tls (keystore/truststore .p12) e rabbitmq-tls, keycloak-tls (PEM)
APPLY=1 bash k8s/pki/generate-pki.sh "$NS"

# 2) Passwords/segredos aleatórios (gerados uma vez em certs/secrets.env; certs/ está no .gitignore)
if [ ! -f certs/secrets.env ]; then
  for v in DB_PASSWORD MQ_PASSWORD KC_ADMIN_PASSWORD ADMIN_PASSWORD PLANNER_PASSWORD ENGINEER_PASSWORD AUDITOR_PASSWORD \
           SVC_AIRCRAFT_SECRET SVC_AIRPORTS_SECRET SVC_FLIGHTOPS_SECRET; do
    echo "$v=$(openssl rand -hex 16)"
  done > certs/secrets.env
fi
# shellcheck disable=SC1091
. certs/passwords.env; . certs/secrets.env
apply() { kubectl -n "$NS" create "$@" --dry-run=client -o yaml | kubectl apply -f -; }

# 3) Keycloak: realm (sem segredos), conta de administração e variáveis que substituem os ${AISAFE_*} do realm
apply configmap keycloak-realm --from-file=aisafe-realm.json=k8s/keycloak/aisafe-realm.json
apply secret generic keycloak-admin --from-literal=username=kcadmin --from-literal=password="$KC_ADMIN_PASSWORD"
apply secret generic keycloak-realm-env \
  --from-literal=AISAFE_ADMIN_PASSWORD="$ADMIN_PASSWORD" --from-literal=AISAFE_PLANNER_PASSWORD="$PLANNER_PASSWORD" \
  --from-literal=AISAFE_ENGINEER_PASSWORD="$ENGINEER_PASSWORD" --from-literal=AISAFE_AUDITOR_PASSWORD="$AUDITOR_PASSWORD" \
  --from-literal=AISAFE_AIRCRAFT_SVC_SECRET="$SVC_AIRCRAFT_SECRET" --from-literal=AISAFE_AIRPORTS_SVC_SECRET="$SVC_AIRPORTS_SECRET" \
  --from-literal=AISAFE_FLIGHTOPS_SVC_SECRET="$SVC_FLIGHTOPS_SECRET"

# 4) RabbitMQ e segredos de cada serviço (o client_secret de serviço é o MESMO que o Keycloak importa do realm)
apply secret generic rabbitmq-secret --from-literal=username=aisafe --from-literal=password="$MQ_PASSWORD"
apply secret generic aircraft-service-secret \
  --from-literal=SPRING_DATASOURCE_USERNAME=aircraft --from-literal=SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" \
  --from-literal=SPRING_RABBITMQ_USERNAME=aisafe --from-literal=SPRING_RABBITMQ_PASSWORD="$MQ_PASSWORD" \
  --from-literal=AISAFE_KEYSTORE_PASSWORD="$KEYSTORE_PASSWORD" --from-literal=AISAFE_SVC_AIRCRAFT_SECRET="$SVC_AIRCRAFT_SECRET"
apply secret generic airport-routes-secret \
  --from-literal=SPRING_DATASOURCE_USERNAME=airport_routes --from-literal=SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" \
  --from-literal=SPRING_RABBITMQ_USERNAME=aisafe --from-literal=SPRING_RABBITMQ_PASSWORD="$MQ_PASSWORD" \
  --from-literal=AISAFE_KEYSTORE_PASSWORD="$KEYSTORE_PASSWORD" --from-literal=AISAFE_SVC_AIRPORTS_SECRET="$SVC_AIRPORTS_SECRET"
apply secret generic flight-ops-service-secret \
  --from-literal=SPRING_DATASOURCE_USERNAME=flightops --from-literal=SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" \
  --from-literal=RABBITMQ_USER=aisafe --from-literal=RABBITMQ_PASSWORD="$MQ_PASSWORD" \
  --from-literal=AISAFE_KEYSTORE_PASSWORD="$KEYSTORE_PASSWORD" --from-literal=AISAFE_SVC_FLIGHTS_SECRET="$SVC_FLIGHTOPS_SECRET"

echo "Secrets e ConfigMaps criados no namespace '$NS'."
echo "Utilizadores de teste do Keycloak (para o ambiente Postman): admin / planner / engineer / auditor -> passwords em certs/secrets.env"

#!/usr/bin/env bash
set -euo pipefail

NS="aisafe"
CERTS_DIR="certs"

kubectl apply -f k8s/base/namespace.yaml

# 1. ConfigMap com o realm do Keycloak
kubectl -n "$NS" create configmap keycloak-realm \
  --from-file=aisafe-realm.json=k8s/keycloak/aisafe-realm.json \
  --dry-run=client -o yaml | kubectl apply -f -

# 2. Secrets TLS / mTLS para cada serviço Java (.p12)
for svc in aircraft-service airport-routes-service flight-ops-service test-client; do
  kubectl -n "$NS" create secret generic "${svc}-tls" \
    --from-file=keystore.p12="${CERTS_DIR}/${svc}.p12" \
    --from-file=truststore.p12="${CERTS_DIR}/truststore.p12" \
    --dry-run=client -o yaml | kubectl apply -f -
done

# 3. Secrets TLS em PEM para RabbitMQ e Keycloak
for svc in rabbitmq keycloak; do
  kubectl -n "$NS" create secret generic "${svc}-tls" \
    --from-file=ca.crt="${CERTS_DIR}/ca.crt" \
    --from-file=tls.crt="${CERTS_DIR}/${svc}.crt" \
    --from-file=tls.key="${CERTS_DIR}/${svc}.key" \
    --dry-run=client -o yaml | kubectl apply -f -
done

echo "Secrets e ConfigMap criados no namespace '$NS'!"
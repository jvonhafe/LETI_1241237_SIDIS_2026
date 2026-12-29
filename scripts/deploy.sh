#!/usr/bin/env bash
# Deploy do zero do AISafe num cluster Kubernetes (kubectl já apontado para o cluster).
# Uso (Git Bash/Linux, na raiz do repo):  bash scripts/deploy.sh [namespace]
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*"
set -euo pipefail
NS="${1:-aisafe}"
cd "$(dirname "$0")/.."
bash k8s/pki/create-k8s-secrets.sh "$NS"

echo "== Infraestrutura (Postgres x3, RabbitMQ TLS, Jaeger) e Keycloak"
kubectl apply -n "$NS" -f k8s/infra/
kubectl apply -n "$NS" -f k8s/keycloak/keycloak.yaml
for d in aircraft-db flight-ops-db airport-routes-db rabbitmq jaeger keycloak; do
  kubectl -n "$NS" rollout status "deploy/$d" --timeout=300s
done

echo "== Microsserviços"
for s in airport-routes aircraft-service flight-ops-service; do
  kubectl apply -n "$NS" -f "k8s/$s/"      # configmap, deployment, service, hpa (não entra em local/ nem blue-green/)
done
for d in airport-routes-service aircraft-service flight-ops-service; do
  kubectl -n "$NS" rollout status "deploy/$d" --timeout=300s
done
kubectl -n "$NS" get pods

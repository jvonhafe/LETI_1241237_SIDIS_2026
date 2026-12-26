#!/usr/bin/env bash
# Uso: ./load.sh hpa [pedidos/s]   |   ./load.sh steady [pedidos/s] [segundos]
# JOB=nome muda o nome do Job; COLOR=green manda a carga para essa cor sem passar pelo Service público
set -euo pipefail
source "$(dirname "$0")/env.sh"
mode=${1:-hpa}; rate=${2:-60}; seconds=${3:-60}
job=${JOB:-load}; aliases="[]"
if [ -n "${COLOR:-}" ]; then
  # O certificado só é válido para "airport-routes-service": esse nome passa a apontar para o Service da cor
  sed -e "s/^  name: airport-routes-service$/  name: airport-routes-$COLOR/" -e "s/^    app: airport-routes-service$/&\n    version: $COLOR/" "$LOCAL_DIR/../service.yaml" | kubectl apply -f - >/dev/null
  aliases="[{ip: $(kubectl get svc "airport-routes-$COLOR" -o jsonpath="{.spec.clusterIP}"), hostnames: [airport-routes-service]}]"
fi
kubectl delete job "$job" --ignore-not-found >/dev/null
kubectl apply -f - >/dev/null <<YAML
apiVersion: batch/v1
kind: Job
metadata: {name: $job}
spec:
  backoffLimit: 0
  template:
    spec:
      restartPolicy: Never
      enableServiceLinks: false
      hostAliases: $aliases
      containers:
        - name: load
          image: eclipse-temurin:17-jdk-alpine
          command: [java, -Xmx256m, /scripts/LoadTest.java, "$mode", "$rate", "$seconds"]
          env:
            - name: KEYSTORE_PASSWORD
              valueFrom: {secretKeyRef: {name: airport-routes-secret, key: AISAFE_KEYSTORE_PASSWORD}}
            - name: USER_PASSWORD
              valueFrom: {secretKeyRef: {name: keycloak-user, key: password}}
          resources: {limits: {memory: 512Mi}}
          volumeMounts: [{name: scripts, mountPath: /scripts}, {name: tls, mountPath: /tls}]
      volumes:
        - {name: scripts, configMap: {name: load-scripts}}
        - {name: tls, secret: {secretName: test-client-tls}}
YAML
echo "Carga iniciada ($mode, $rate pedidos/s). Resultado: kubectl logs -f job/$job"

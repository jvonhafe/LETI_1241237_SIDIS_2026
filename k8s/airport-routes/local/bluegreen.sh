#!/usr/bin/env bash
# Troca blue -> green -> blue com carga constante, para contar os pedidos perdidos. Segue ../blue-green/README.md.
# Aqui as duas cores usam a mesma imagem: testa-se a troca, não uma versão nova.
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
now() { date +%T; }
point_to() {
  kubectl patch service airport-routes-service -p "{\"spec\":{\"selector\":{\"app\":\"airport-routes-service\",\"version\":\"$1\"}}}" >/dev/null
  kubectl patch hpa airport-routes-hpa -p "{\"spec\":{\"scaleTargetRef\":{\"name\":\"airport-routes-service-$1\"}}}" >/dev/null
  echo "$(now) Service e HPA apontam para $1"
}
# Pedidos de aquecimento: uma JVM acabada de arrancar, com 0,5 CPU, é lenta demais para receber logo todo o tráfego
warm_up() {
  JOB=warm-up COLOR=$1 ./load.sh steady 10 45 >/dev/null
  kubectl wait --for=condition=complete job/warm-up --timeout=120s >/dev/null
  echo "$(now) $1 aquecido"
}
render blue "$IMAGE" | kubectl apply -f - >/dev/null
kubectl rollout status deploy/airport-routes-service-blue --timeout=180s | tail -1
warm_up blue
point_to blue
kubectl delete deploy airport-routes-service --ignore-not-found >/dev/null

./load.sh steady 20 200
render green "$IMAGE" | kubectl apply -f - >/dev/null
kubectl rollout status deploy/airport-routes-service-green --timeout=180s | tail -1
warm_up green
point_to green
sleep 30
point_to blue
echo "$(now) rollback feito"
sleep 10
kubectl scale deploy/airport-routes-service-green --replicas=0 >/dev/null
echo "$(now) green desligado"
kubectl wait --for=condition=complete job/load --timeout=240s >/dev/null
kubectl logs job/load

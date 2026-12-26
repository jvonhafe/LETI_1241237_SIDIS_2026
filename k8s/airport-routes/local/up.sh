#!/usr/bin/env bash
# Cria o ambiente local completo. Precisa de Docker a correr, Java 17 e openssl (vem com o Git Bash).
# Pode correr-se de novo: mantém as passwords e os certificados já gerados.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=../../..
mkdir -p certs   # ignorado pelo Git (.gitignore: certs/)

echo "1/5 Imagem e cluster"
docker image inspect airport-routes-service:p3 >/dev/null 2>&1 || docker build -t airport-routes-service:p3 "$ROOT/airportRoutes-service/demo"
if ! docker inspect aisafe-k3s >/dev/null 2>&1; then
  docker run -d --name aisafe-k3s --hostname aisafe-k3s --privileged --memory 6g \
    -p 127.0.0.1:16443:6443 -p 127.0.0.1:30091:30091 -p 127.0.0.1:30300:30300 -p 127.0.0.1:30686:30686 \
    -p 127.0.0.1:30909:30909 -p 127.0.0.1:31672:31672 \
    rancher/k3s:v1.36.8-k3s1 server --disable=traefik --tls-san=127.0.0.1 >/dev/null
else
  docker start aisafe-k3s >/dev/null
fi
until docker exec aisafe-k3s kubectl get nodes 2>/dev/null | grep -q ' Ready'; do sleep 2; done
docker exec aisafe-k3s crictl images 2>/dev/null | grep -q 'airport-routes-service *p3 ' ||
  docker save airport-routes-service:p3 | docker exec -i aisafe-k3s ctr images import - >/dev/null
docker exec aisafe-k3s kubectl config view --raw | sed 's|https://127.0.0.1:6443|https://127.0.0.1:16443|' > certs/kubeconfig
source ./env.sh
kubectl create namespace aisafe --dry-run=client -o yaml | kubectl apply -f - >/dev/null
kubectl config set-context --current --namespace=aisafe >/dev/null

echo "2/5 Passwords e certificados de teste"
cd certs
if [ ! -f passwords.env ]; then
  for v in DB_PASSWORD MQ_PASSWORD KEYSTORE_PASSWORD SVC_SECRET USER_PASSWORD; do echo "$v=$(openssl rand -hex 16)"; done > passwords.env
fi
source passwords.env
if [ ! -f truststore.p12 ]; then
  openssl req -x509 -newkey rsa:2048 -nodes -days 90 -keyout ca.key -out ca.crt -subj "/O=AISafe/CN=AISafe Local Test CA" \
    -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
  for n in airport-routes-service rabbitmq keycloak test-client; do
    openssl req -newkey rsa:2048 -nodes -keyout "$n.key" -out "$n.csr" -subj "/O=AISafe/CN=$n" 2>/dev/null
    printf 'subjectAltName=DNS:%s,DNS:localhost\nextendedKeyUsage=serverAuth,clientAuth\n' "$n" > "$n.ext"
    openssl x509 -req -in "$n.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days 90 -extfile "$n.ext" -out "$n.crt" 2>/dev/null
  done
  openssl pkcs12 -export -name aisafe -in airport-routes-service.crt -inkey airport-routes-service.key -certfile ca.crt \
    -out keystore.p12 -passout "pass:$KEYSTORE_PASSWORD"
  keytool -importcert -noprompt -alias aisafe-ca -file ca.crt -storetype PKCS12 -keystore truststore.p12 -storepass "$KEYSTORE_PASSWORD" 2>/dev/null
fi
cat > realm.json <<JSON
{"realm":"aisafe","enabled":true,"accessTokenLifespan":3600,
 "roles":{"realm":[{"name":"ADMIN"},{"name":"FLIGHT_PLANNER"},{"name":"MAINTENANCE_ENGINEER"},{"name":"AUDITOR"},{"name":"SERVICE"}]},
 "clients":[{"clientId":"aisafe-cli","enabled":true,"publicClient":true,"directAccessGrantsEnabled":true,"standardFlowEnabled":false,
   "protocolMappers":[{"name":"aud-airport-routes","protocol":"openid-connect","protocolMapper":"oidc-audience-mapper",
     "config":{"included.custom.audience":"airport-routes-service","access.token.claim":"true"}}]}],
 "users":[$(for u in admin:ADMIN planner:FLIGHT_PLANNER auditor:AUDITOR service:SERVICE; do
   printf '%s{"username":"%s","enabled":true,"emailVerified":true,"email":"%s@aisafe.test","firstName":"%s","lastName":"Teste","credentials":[{"type":"password","value":"%s"}],"realmRoles":["%s"]}' \
     "${sep:-}" "${u%%:*}" "${u%%:*}" "${u%%:*}" "$USER_PASSWORD" "${u##*:}"; sep=,; done)]}
JSON
apply() { kubectl create "$@" --dry-run=client -o yaml | kubectl apply -f - >/dev/null; }
apply secret generic airport-routes-secret --from-literal=SPRING_DATASOURCE_USERNAME=airport_routes \
  --from-literal=SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" --from-literal=SPRING_RABBITMQ_USERNAME=airport_routes \
  --from-literal=SPRING_RABBITMQ_PASSWORD="$MQ_PASSWORD" --from-literal=AISAFE_KEYSTORE_PASSWORD="$KEYSTORE_PASSWORD" \
  --from-literal=AISAFE_SVC_AIRPORTS_SECRET="$SVC_SECRET"
apply secret generic airport-routes-tls --from-file=keystore.p12 --from-file=truststore.p12
for n in rabbitmq keycloak; do
  apply secret generic "$n-tls" --from-file=ca.crt --from-file=tls.crt="$n.crt" --from-file=tls.key="$n.key"
done
openssl pkcs12 -export -name test-client -in test-client.crt -inkey test-client.key -out test-client.p12 -passout "pass:$KEYSTORE_PASSWORD"
apply secret generic test-client-tls --from-file=keystore.p12=test-client.p12 --from-file=truststore.p12
apply secret generic keycloak-realm --from-file=realm.json
apply secret generic keycloak-user --from-literal=password="$USER_PASSWORD"
cd ..
apply configmap grafana-dashboards --from-file=airport-routes.json=dashboard.json
apply configmap load-scripts --from-file=LoadTest.java

echo "3/5 PostgreSQL, RabbitMQ (TLS) e Keycloak"
kubectl apply -f infra.yaml >/dev/null
for d in airport-routes-db rabbitmq keycloak; do kubectl rollout status "deploy/$d" --timeout=240s; done
echo "4/5 Prometheus, Grafana e Jaeger"
kubectl apply -f observability.yaml >/dev/null
for d in prometheus grafana jaeger; do kubectl rollout status "deploy/$d" --timeout=240s; done
echo "5/5 airport-routes-service (manifests originais, com a imagem local)"
kubectl apply -f ../configmap.yaml -f ../service.yaml >/dev/null
sed "s|image: .*|image: $IMAGE|" ../deployment.yaml | kubectl apply -f - >/dev/null
kubectl apply -f ../hpa.yaml >/dev/null
kubectl rollout status deploy/airport-routes-service --timeout=240s
echo "Grafana http://localhost:30300/d/airport-routes | Jaeger http://localhost:30686 | Prometheus http://localhost:30909 | RabbitMQ http://localhost:31672"

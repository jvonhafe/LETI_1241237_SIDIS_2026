#!/usr/bin/env bash
# AISafe - PKI privada do grupo 3DB-G03 (A3).
# Gera: CA privada (SHA-256) + certificado por serviço (SAN, serverAuth+clientAuth) + keystores/truststore PKCS12
# e (opcional) cria os Secrets Kubernetes. Nada disto vai para o Git (certs/ está no .gitignore).
# Uso (Git Bash / Linux):  ./k8s/pki/generate-pki.sh [namespace]     ->  só gera ficheiros em ./certs
#                          APPLY=1 ./k8s/pki/generate-pki.sh aisafe  ->  gera e faz kubectl apply dos Secrets
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*"
set -euo pipefail
NS="${1:-aisafe}"
OUT="${OUT:-certs}"
DAYS="${DAYS:-365}"
SERVICES=(aircraft-service airport-routes-service flight-ops-service rabbitmq keycloak test-client)
# nome do Secret por serviço (airport-routes mantém o nome já usado nos manifests do colega)
secret_name() { case "$1" in airport-routes-service) echo airport-routes-tls;; *) echo "$1-tls";; esac; }

mkdir -p "$OUT"; cd "$OUT"
[ -f passwords.env ] || echo "KEYSTORE_PASSWORD=$(openssl rand -hex 16)" > passwords.env
# shellcheck disable=SC1091
. ./passwords.env

# 1) CA privada: RSA 4096, assinatura SHA-256 (MD5/SHA-1 rejeitados - ver ADR 0007)
if [ ! -f ca.key ]; then
  openssl req -x509 -newkey rsa:4096 -sha256 -nodes -days $((DAYS*3)) -keyout ca.key -out ca.crt \
    -subj "/O=AISafe/OU=3DB-G03/CN=AISafe Private CA" \
    -addext "basicConstraints=critical,CA:TRUE,pathlen:0" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
fi

# 2) certificado por serviço (SAN: nome curto, FQDN do cluster, localhost)
for n in "${SERVICES[@]}"; do
  [ -f "$n.crt" ] && continue
  openssl req -newkey rsa:2048 -nodes -keyout "$n.key" -out "$n.csr" -subj "/O=AISafe/CN=$n" 2>/dev/null
  printf 'subjectAltName=DNS:%s,DNS:%s.%s.svc,DNS:%s.%s.svc.cluster.local,DNS:localhost,IP:127.0.0.1\nbasicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth,clientAuth\n' \
    "$n" "$n" "$NS" "$n" "$NS" > "$n.ext"
  openssl x509 -req -sha256 -in "$n.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days "$DAYS" -extfile "$n.ext" -out "$n.crt" 2>/dev/null
  rm -f "$n.csr" "$n.ext"
done

# 3) keystores (alias "aisafe", como esperam os application.properties) + truststore com a CA
for n in aircraft-service airport-routes-service flight-ops-service test-client; do
  openssl pkcs12 -export -name aisafe -in "$n.crt" -inkey "$n.key" -certfile ca.crt -out "$n.p12" -passout "pass:$KEYSTORE_PASSWORD"
done
rm -f truststore.p12
keytool -importcert -noprompt -alias aisafe-ca -file ca.crt -storetype PKCS12 -keystore truststore.p12 -storepass "$KEYSTORE_PASSWORD" >/dev/null 2>&1

# 4) verificação: algoritmo de assinatura tem de ser sha256WithRSAEncryption em todos
for f in ca.crt $(printf '%s.crt ' "${SERVICES[@]}"); do
  alg=$(openssl x509 -in "$f" -noout -text | awk -F': ' '/Signature Algorithm/{print $2; exit}')
  printf '%-32s %s\n' "$f" "$alg"; [ "$alg" = "sha256WithRSAEncryption" ] || { echo "ERRO: algoritmo inesperado em $f"; exit 1; }
  [ "$f" = ca.crt ] || openssl verify -CAfile ca.crt "$f" >/dev/null
done

# 5) Secrets Kubernetes (service-tls: keystore.p12 + truststore.p12 | rabbitmq/keycloak: PEM)
emit() { # $1 = nome do secret, resto = args --from-file
  local s="$1"; shift
  kubectl -n "$NS" create secret generic "$s" "$@" --dry-run=client -o yaml
  echo "---"
}
manifests() {
  for n in aircraft-service airport-routes-service flight-ops-service; do
    emit "$(secret_name "$n")" --from-file=keystore.p12="$n.p12" --from-file=truststore.p12
  done
  emit test-client-tls --from-file=keystore.p12=test-client.p12 --from-file=truststore.p12
  for n in rabbitmq keycloak; do emit "$n-tls" --from-file=ca.crt --from-file=tls.crt="$n.crt" --from-file=tls.key="$n.key"; done
}
if [ "${APPLY:-0}" = "1" ]; then
  kubectl get ns "$NS" >/dev/null 2>&1 || kubectl create ns "$NS"
  manifests | kubectl apply -f -
  echo "Secrets *-tls aplicados no namespace $NS"
else
  echo "Ficheiros gerados em $(pwd). Para criar os Secrets: APPLY=1 $0 $NS"
fi

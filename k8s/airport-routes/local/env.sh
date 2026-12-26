# Usa só o cluster local: não altera o ~/.kube/config. Carregar com: source env.sh
LOCAL_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export KUBECONFIG="$LOCAL_DIR/certs/kubeconfig"
command -v cygpath >/dev/null && KUBECONFIG="$(cygpath -m "$KUBECONFIG")"
command -v kubectl >/dev/null || export PATH="$PATH:/c/Program Files/Docker/Docker/resources/bin"
export MSYS_NO_PATHCONV=1
IMAGE=airport-routes-service:p3
# Gera o Deployment de uma cor (blue ou green) a partir do deployment.yaml original
render() {
  sed -e "s|^  name: airport-routes-service$|  name: airport-routes-service-$1|" \
      -e "s|^\( *\)app: airport-routes-service$|&\n\1version: $1|" \
      -e "s|image: .*|image: $2|" "$LOCAL_DIR/../deployment.yaml"
}

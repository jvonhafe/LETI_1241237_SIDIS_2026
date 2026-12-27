# Deploy Blue-Green (variante D1)

Há dois Deployments iguais, `airport-routes-service-blue` e `airport-routes-service-green`, e um só Service.
O tráfego muda de um para o outro ao alterar a label `version` no selector do Service. Os manifests da pasta acima
não mudam: os dois Deployments são gerados a partir de `deployment.yaml`.

> Testado num cluster local com `local/bluegreen.sh`, que faz estes passos sob carga. Resultados nas [notas do P3](../../../airportRoutes-service/docs/P3_SERVICE_NOTES.md).

## 1. Gerar e aplicar uma cor

Na pasta `k8s/airport-routes/` (Git Bash). `IMAGE` é a imagem dessa versão, com `<ORG>` já substituído.

```bash
render() { # uso: render blue ghcr.io/<ORG>/airport-routes-service:1.0.0
  sed -e "s|^  name: airport-routes-service$|  name: airport-routes-service-$1|" \
      -e "s|^\( *\)app: airport-routes-service$|&\n\1version: $1|" \
      -e "s|image: .*|image: $2|" deployment.yaml
}
render blue "$IMAGE" | kubectl apply -f -
```

Na primeira vez, apontar o Service para blue e **apagar o Deployment sem cor**, que tem os mesmos `app` e filas:

```bash
kubectl patch service airport-routes-service -p '{"spec":{"selector":{"app":"airport-routes-service","version":"blue"}}}'
kubectl delete deployment airport-routes-service
```

## 2. Lançar green e trocar

```bash
render green "$IMAGE_NOVA" | kubectl apply -f -
kubectl rollout status deployment/airport-routes-service-green
kubectl patch service airport-routes-service -p '{"spec":{"selector":{"app":"airport-routes-service","version":"green"}}}'
kubectl patch hpa airport-routes-hpa -p '{"spec":{"scaleTargetRef":{"name":"airport-routes-service-green"}}}'
```

Voltar atrás: repetir os dois `patch` com `blue`. Quando green estiver validado:
`kubectl scale deployment/airport-routes-service-blue --replicas=0`.

## Cuidados

- **Aquecer green antes da troca.** Um pod *ready* acabado de arrancar ainda é lento. No teste, sem aquecimento falharam 18% dos pedidos REST; com 45 s de pedidos antes da troca, 0,3% num teste e nenhum no seguinte.
- **O Service só controla REST e gRPC.** As filas `sfo.t2.*` são partilhadas: assim que green arranca, começa a consumir
  comandos T2, mesmo sem tráfego HTTP. As duas versões têm por isso de aceitar as mesmas mensagens (contrato Pact D1).
- **Se blue ainda usar a exchange da saga antiga (*direct*), a troca não é possível sem paragem.** Green não a consegue redeclarar como *topic*. Ver [como apagar a antiga](../../../airportRoutes-service/README.md#broker-já-usado-apagar-primeiro-a-exchange-e-a-fila-antigas).
- **A BD também é partilhada.** Enquanto as duas cores existirem, só são seguras mudanças de esquema aditivas.
- **As ligações gRPC são longas** e ficam em blue depois da troca, até o cliente religar ou blue ser desligado.

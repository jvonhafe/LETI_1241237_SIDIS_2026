# ADR 5 — gRPC para consultas internas

**Estado:** aceite no servidor; o cliente no `flight-ops-service` está por fazer

## Contexto
O `flight-ops-service` precisa de consultar uma rota ou o estado de um aeroporto com resposta imediata. A API REST é pública e a saga é assíncrona.

## Decisão
| Canal | Uso |
|---|---|
| REST | clientes externos |
| gRPC (9090) | consultas síncronas entre serviços, só leitura |
| RabbitMQ | mudanças de estado: saga T2 e eventos de domínio |

O contrato é o `airport_routes.proto`, no pacote `aisafe.airportroutes.v1`. A biblioteca é o Spring gRPC 1.0.3, a linha compatível com o Spring Boot 4.0.x.

## Alternativas
- **REST também entre serviços:** funciona, mas sem contrato tipado nem stubs gerados.
- **Reservar o slot por gRPC:** se este serviço estivesse em baixo, a saga falhava logo. Pela fila, o comando espera.

## Consequências
- O cliente tem de definir prazo, repetições e circuit breaker (G=3: 950 ms, 2 repetições, 55% em 13 chamadas).
- Um Service `ClusterIP` equilibra ligações, não chamadas. Como o gRPC mantém a ligação aberta, as réplicas novas do HPA podem ficar sem tráfego. Solução: Service *headless* com `round_robin` no cliente.
- Só se acrescentam campos novos; mudar um número ou tipo quebra os clientes. O `AirportRoutesProtoContractTest` deteta-o.

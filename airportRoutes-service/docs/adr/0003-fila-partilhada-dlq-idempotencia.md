# ADR 3 — Comandos T2 em fila partilhada, com DLQ e idempotência

**Estado:** aceite

## Contexto
Um comando T2 deve ser executado por **uma** réplica. Um evento de domínio (CQRS) deve chegar a quem mantém read models. O RabbitMQ entrega pelo menos uma vez, logo há duplicados.

## Decisão
- **Comandos:** filas `sfo.t2.reserve.commands` e `sfo.t2.release.commands`, partilhadas por todas as réplicas (*competing consumers*).
- **Eventos de domínio:** fila `airport-routes.sync.<porta>`, como no P2.
- **Falhas:** à primeira exceção, o comando vai para `sfo.t2.commands.dlq`, sem repetição automática.
- **Idempotência por mensagem:** o `messageId` fica em `processed_messages`, na mesma transação da reserva.
- **Idempotência por saga:** `sagaId` é único em `slot_reservations`. Um segundo pedido da mesma saga devolve o slot já reservado.
- **Topologia igual à do `flight-ops-service`:** `aisafe.saga.exchange` é *topic* e `sfo.t2.replies` tem `x-dead-letter-exchange=aisafe.saga.dlx` e `x-dead-letter-routing-key=sfo.t2.replies.dlq`. O broker recusa declarações diferentes para o mesmo nome.

## Alternativas
- **Uma fila por instância também para comandos:** cada réplica reservaria um slot.
- **Repetir com *requeue*:** uma mensagem inválida ficaria em ciclo infinito.

## Consequências
- Se o serviço estiver em baixo (F3), os comandos esperam na fila durável.
- Em K8s, todos os pods usam a porta 8091 e partilham `airport-routes.sync.8091`. É o pretendido com a BD partilhada: basta um pod atualizar o read model.
- **Uma falha transitória, como a BD em baixo, também vai para a DLQ.** Reenvio descrito no [README](../../README.md#operar-a-dlq-dos-comandos-t2).
- **Num broker já usado,** a exchange *direct* e a fila de respostas antigas têm de ser apagadas antes ([README](../../README.md#broker-já-usado-apagar-primeiro-a-exchange-e-a-fila-antigas)).
- **Limitação:** a BD e o RabbitMQ não partilham a transação. Se o serviço cair depois de gravar e antes de responder, a repetição do mesmo `messageId` é ignorada e a resposta perde-se. O orquestrador deve repetir com um `messageId` novo e o mesmo `sagaId`. A solução completa seria uma *outbox*.

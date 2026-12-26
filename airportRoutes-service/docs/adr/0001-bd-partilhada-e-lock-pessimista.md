# ADR 1 — BD partilhada entre réplicas, com lock pessimista

**Estado:** aceite (substitui a decisão do P2 de uma BD por instância)

## Contexto
No P2, cada instância tinha a sua BD e sincronizava-se por eventos. No P3, o passo T2 reserva slots com capacidade limitada por aeroporto e hora. Com uma BD por réplica, duas réplicas podiam vender o mesmo último slot.

## Decisão
Todas as réplicas usam a mesma BD do serviço: PostgreSQL em K8s, H2 com `AUTO_SERVER` em dev. Os outros serviços não lhe acedem.
A reserva corre numa transação que bloqueia a linha do aeroporto de partida (`PESSIMISTIC_WRITE`) antes de contar os slots ocupados.

## Alternativas
- **BD por instância (P2):** exigiria consenso entre réplicas para não exceder a capacidade.
- **Lock otimista (`@Version`):** com concorrência no mesmo aeroporto, falha e obriga a repetir. Aqui, um comando falhado iria para a DLQ.

## Consequências
- Não há *overbooking* e o HPA pode criar réplicas sem as sincronizar.
- As reservas do mesmo aeroporto correm uma de cada vez. As de aeroportos diferentes não se bloqueiam.
- A BD passa a ser um ponto único de falha do serviço.
- Verificado com 2 réplicas e PostgreSQL: 30 comandos para 2 slots deram exatamente 2 reservas.
- Sob carga, o conjunto de ligações à BD de cada réplica esgota-se antes de o HPA reagir (ver [notas](../P3_SERVICE_NOTES.md)).

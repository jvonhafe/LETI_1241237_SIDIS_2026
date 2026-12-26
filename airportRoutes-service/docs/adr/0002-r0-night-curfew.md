# ADR 2 — Regra R0: Night Curfew

**Estado:** aceite

## Contexto
A variante R0 proíbe partidas durante o período noturno do aeroporto. Os comandos trazem a hora em UTC, mas o curfew é definido na hora local.

## Decisão
- `NightCurfewValidator` converte a partida para a hora local, com o `ZoneId` do aeroporto, e testa o intervalo semiaberto **`[início, fim)`**. Com 23:00–06:00, uma partida às 23:00 é rejeitada e às 06:00 é aceite.
- Se o início for depois do fim, o intervalo atravessa a meia-noite.
- A regra aplica-se só ao aeroporto de **partida**. Resposta: `REJECTED` com `NIGHT_CURFEW_VIOLATION`.
- Aeroporto sem curfew: sem restrição. Curfew sem fuso horário: erro de configuração, o comando vai para a DLQ.

## Alternativas
- **Guardar o curfew em UTC:** ficaria errado uma hora durante metade do ano.
- **Offset fixo em vez de `ZoneId`:** não acompanha a mudança de hora.

## Consequências
- O horário de verão é tratado pelo `ZoneId`. Na noite em que o relógio recua, as duas ocorrências da mesma hora local são tratadas da mesma forma.
- A API REST ainda não permite definir o curfew; só o seed o faz.

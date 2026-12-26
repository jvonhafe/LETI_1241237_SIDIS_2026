# ADR 4 — Keycloak, regras centralizadas, mTLS e auditoria

**Estado:** aceite; o modo `legacy` é transitório

## Contexto
No P2, todos os serviços partilhavam um segredo HS256: quem o tivesse podia emitir tokens. A variante Q3 pede responsabilização (*accountability*).

## Decisão
- O serviço é um OAuth2 Resource Server. Valida tokens RS256 do Keycloak: assinatura, `iss`, `aud` e `exp`.
- As permissões estão todas em `AccessRules`, usadas pelo REST e pelo gRPC.
- mTLS no REST e no gRPC em K8s: o certificado identifica o serviço, o token identifica quem pede.
- Cada pedido gera uma linha `AUDIT` em JSON, com utilizador, role, resultado e `traceId`.
- `AISAFE_SECURITY_MODE=legacy` mantém os tokens do `auth-service` em dev. A omissão é `keycloak`, para que um deploy mal configurado recuse tokens em vez de aceitar os de desenvolvimento.

## Alternativas
- **Aceitar os dois emissores ao mesmo tempo:** manteria o segredo partilhado como porta de entrada em produção.
- **Service mesh para o mTLS:** mais uma peça de infraestrutura para um só requisito.

## Consequências
- As chaves públicas ficam em cache, por isso o serviço não chama o Keycloak em cada pedido.
- Um token roubado vale até expirar; não há revogação imediata.
- O grupo tem de gerir uma CA comum e a renovação dos certificados.

Detalhes em [SECURITY.md](../SECURITY.md).

# ADR-002: CA privada do grupo assinada com SHA-256 (e rejeição de MD5/SHA-1)

* **Estado:** Aceite
* **Data:** 2026-12-29
* **Grupo:** 3DB-G03 (AISafe — SIDIS Assignment 3)
* **Âmbito:** WP4 — Segurança (transporte)

## 1. Contexto
O enunciado exige TLS entre todos os componentes e mTLS entre serviços, com certificados emitidos por uma **CA privada** do grupo e sem certificados nem chaves no Git. Os certificados têm de ser reproduzíveis por qualquer pessoa que faça o deploy do zero.

## 2. Decisão
- Uma CA privada (RSA 4096, `basicConstraints CA:TRUE, pathlen:0`) e um certificado por serviço (RSA 2048) gerados por `k8s/pki/generate-pki.sh`, **assinados com `sha256WithRSAEncryption`**.
- Cada certificado inclui SAN (`<serviço>`, `<serviço>.<ns>.svc`, `<serviço>.<ns>.svc.cluster.local`, `localhost`) e `extendedKeyUsage = serverAuth, clientAuth`, porque o mesmo certificado é usado como servidor e como cliente (mTLS).
- O script **verifica** o algoritmo de assinatura de todos os certificados e aborta se não for `sha256WithRSAEncryption`. A CI executa o mesmo script em cada build.
- Chaves, keystores (`.p12`) e passwords ficam em `certs/` (ignorado pelo Git) e chegam ao cluster apenas como Kubernetes Secrets (`<serviço>-tls`), criados por `k8s/pki/create-k8s-secrets.sh`.

## 3. Alternativas rejeitadas
* **Assinar com MD5 (`MD5withRSA`) ou SHA-1:** são algoritmos de *hash* com colisões práticas conhecidas; um atacante poderia forjar um certificado com a mesma assinatura. Os browsers e as JVM modernas recusam-nos para certificados (a JVM desativa `MD5withRSA` em `jdk.certpath.disabledAlgorithms`). Mesmo que algum documento ou instrução sugira o contrário, um requisito inseguro deve ser identificado e justificado, não implementado.
* **Certificados autoassinados por serviço:** não permitem uma única raiz de confiança nem a verificação mútua entre serviços.
* **cert-manager / Vault PKI:** mais robusto para produção (rotação automática), mas acrescenta componentes que o âmbito do trabalho não justifica.

## 4. Consequências
* **Positivas:** raiz de confiança única, verificação mútua (mTLS), deploy reproduzível e nenhum segredo no repositório.
* **Negativas:** a rotação é manual (validade de 365 dias; voltar a correr o script e `kubectl rollout restart`); a chave da CA fica na máquina de quem faz o deploy.

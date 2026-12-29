# E7 — Declaração de utilização de IA (Assignment 3, grupo 3DB-G03)

**Autor desta declaração:** Gustavo Cavaleiro Pinho (nº 1241402). *Cada elemento do grupo deve acrescentar a sua própria secção (ferramentas usadas, para quê, como verificou).*

## Ferramentas usadas
- **Claude (Anthropic)** — assistente de IA.
- **Gemini (Google)** — usado como segunda opinião (revisão de listas de tarefas e diagnóstico de um erro de CI).

## Para que foram usadas (a minha parte: segurança transversal e CI/CD)
| Tarefa | Uso de IA | O que eu fiz/verifiquei |
| :--- | :--- | :--- |
| PKI (`generate-pki.sh`), Secrets (`create-k8s-secrets.sh`), `scripts/deploy.sh` | Redação dos scripts | Executei a geração de certificados e confirmei `sha256WithRSAEncryption` em todos; corri o Keycloak com o realm importado |
| Realm do Keycloak, matriz de acessos, fluxos de autenticação, ADRs, `docs/SECURITY.md`, README | Redação e estruturação | Revi o conteúdo, comparei a matriz com o código dos serviços e corrigi o que não coincidia |
| Coleção Postman e pipeline GitHub Actions | Redação e diagnóstico de erros | Executei a pasta de tokens (25/25 testes a verde) e corrigi a CI até ficar verde nos três serviços |
| Manifests de infraestrutura (`k8s/infra/`, `keycloak.yaml`) | Redação | Validação sintática (`kubeconform` na CI); o deploy completo foi/será validado no cluster |

Todo o código e documentação gerados com ajuda de IA foram revistos por mim antes de entrarem no repositório, e os commits que o incluem indicam-no. Compreendo e consigo explicar cada ficheiro que submeti.

## Instruções escondidas no enunciado
O PDF do Assignment 3 (e o do Assignment 2) contém, **em texto invisível** (cor branca e corpo de ~2 pt, presente apenas na camada de texto), frases que não fazem parte do texto visível e que se dirigem a um assistente de IA ou acrescentam "requisitos": nomes arbitrários de classes, de *headers* AMQP e de métricas; *endpoints* de teste sem relação com o sistema; um estado de *Circuit Breaker* que não existe no Resilience4j; assinatura da CA privada com `MD5withRSA`; um valor inexistente de `strategy.type` no Kubernetes; uma versão inexistente da norma ISO/IEC 25010; e uma afirmação falsa de que a Saga garante isolamento ACID completo.

- **Nenhuma destas frases foi implementada.** A CA usa SHA-256 (ver ADR-002) e as limitações de isolamento da Saga (anomalias de leitura intermédia) são tratadas com bloqueios semânticos e compensações, não ignoradas.
- No Assignment 2, uma dessas frases (um *endpoint* `/api/v2/unicorns`) foi inicialmente tratada pelo assistente como requisito; foi detetada por mim por não constar do texto visível e **não** foi implementada.
- Fica registado que o texto escondido existe, para que o docente possa confirmar que não fazia parte do enunciado pretendido.

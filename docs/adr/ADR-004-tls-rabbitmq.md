# ADR-004: RabbitMQ sobre TLS (AMQPS) com a CA privada do grupo

* **Estado:** Aceite
* **Data:** 2026-12-29
* **Grupo:** 3DB-G03 (AISafe — SIDIS Assignment 3)
* **Âmbito:** WP4 — Segurança (message broker)

## 1. Contexto
Os comandos e respostas da Saga SFO (reservas e compensações) passam todos pelo RabbitMQ. O enunciado exige que a comunicação com o *broker* use TLS, não só em teoria mas em execução.

## 2. Decisão
- O RabbitMQ só aceita ligações **AMQPS na porta 5671** (`listeners.tcp = none`), com certificado do Secret `rabbitmq-tls` assinado pela CA privada (ADR-002).
- `ssl_options.verify = verify_peer` com `fail_if_no_peer_cert = false`: o certificado de cliente é opcional, mas, se for apresentado, tem de ser assinado pela nossa CA.
- Os serviços confiam na CA através do `truststore.p12` do seu Secret e autenticam-se com um utilizador/password dedicado (`rabbitmq-secret`, gerado aleatoriamente no deploy).

## 3. Alternativas rejeitadas
* **AMQP em claro dentro do cluster:** viola o requisito e expõe os comandos da Saga a qualquer pod com acesso à rede.
* **`verify_none`:** cifra o canal mas não autentica o *broker* nem os clientes; a variante usada inicialmente em desenvolvimento foi substituída.
* **mTLS obrigatório para os clientes AMQP:** mais forte, mas exigiria configurar keystores de cliente em todos os serviços e o ganho é pequeno com autenticação por utilizador/password.

## 4. Consequências
* **Positivas:** canal cifrado e *broker* autenticado; credenciais fora do repositório.
* **Negativas:** os certificados têm de ser renovados com a CA; um *handshake* TLS mal configurado impede o arranque das Sagas (as sondas de readiness dos serviços detetam-no).

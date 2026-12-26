package com.aisafe.config;

import io.grpc.TlsServerCredentials.ClientAuth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration;
import org.springframework.boot.amqp.autoconfigure.RabbitProperties;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.grpc.server.autoconfigure.GrpcServerProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * As variáveis do ConfigMap chegam às propriedades reais do Spring Boot (application.properties, sem o perfil test).
 * Só cria a ConnectionFactory: não liga a nenhum broker.
 */
class TransportPropertiesTest {

    private static final String PASSWORD = "so-para-teste";

    @TempDir
    private Path dir;
    private String truststore;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(SslAutoConfiguration.class, RabbitAutoConfiguration.class));

    @BeforeEach
    void createTruststore() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        Path file = dir.resolve("truststore.p12");
        try (OutputStream out = Files.newOutputStream(file)) {
            store.store(out, PASSWORD.toCharArray());
        }
        truststore = file.toUri().toString();
    }

    private static <T> T bind(Environment environment, String prefix, Class<T> type) {
        return Binder.get(environment).bind(prefix, type).get();
    }

    @Test
    void emDevLocalNaoHaTls() {
        runner.run(context -> {
            assertFalse(rabbit(context.getBean(CachingConnectionFactory.class)).isSSL());
            var grpc = bind(context.getEnvironment(), "spring.grpc.server", GrpcServerProperties.class);
            assertEquals(9090, grpc.getPort());
            assertFalse(grpc.getSsl().getEnabled());
        });
    }

    @Test
    void variaveisDoKubernetesLigamOTls() {
        runner.withPropertyValues("SPRING_RABBITMQ_PORT=5671", "SPRING_RABBITMQ_SSL_ENABLED=true",
                "AISAFE_TLS_TRUSTSTORE=" + truststore, "AISAFE_KEYSTORE_PASSWORD=" + PASSWORD,
                "GRPC_SERVER_PORT=9191", "GRPC_TLS_ENABLED=true", "GRPC_TLS_CLIENT_AUTH=REQUIRE").run(context -> {
            var factory = context.getBean(CachingConnectionFactory.class);
            assertTrue(rabbit(factory).isSSL());
            assertEquals(5671, factory.getPort());
            var ssl = bind(context.getEnvironment(), "spring.rabbitmq", RabbitProperties.class).getSsl();
            assertEquals(truststore, ssl.getTrustStore(), "por omissão, a truststore do serviço");
            assertEquals("PKCS12", ssl.getTrustStoreType());
            assertTrue(ssl.isValidateServerCertificate());
            assertTrue(ssl.isVerifyHostname());

            var grpc = bind(context.getEnvironment(), "spring.grpc.server", GrpcServerProperties.class);
            assertEquals(9191, grpc.getPort());
            assertTrue(grpc.getSsl().getEnabled());
            assertEquals(ClientAuth.REQUIRE, grpc.getSsl().getClientAuth());
        });
    }

    @Test
    void truststoreDedicadaDoRabbitTemPrioridade() {
        runner.withPropertyValues("SPRING_RABBITMQ_SSL_ENABLED=true", "AISAFE_TLS_TRUSTSTORE=file:/nao/existe.p12",
                "SPRING_RABBITMQ_SSL_TRUST_STORE=" + truststore,
                "SPRING_RABBITMQ_SSL_TRUST_STORE_PASSWORD=" + PASSWORD)
                .run(context -> assertTrue(rabbit(context.getBean(CachingConnectionFactory.class)).isSSL()));
    }

    @Test
    void truststoreEmFaltaImpedeOArranqueEmVezDeLigarSemValidar() {
        runner.withPropertyValues("SPRING_RABBITMQ_SSL_ENABLED=true", "AISAFE_TLS_TRUSTSTORE=file:/nao/existe.p12")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    private static com.rabbitmq.client.ConnectionFactory rabbit(CachingConnectionFactory factory) {
        return factory.getRabbitConnectionFactory();
    }
}

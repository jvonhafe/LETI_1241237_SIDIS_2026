package com.aisafe.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** REST com as variáveis do ConfigMap (SERVER_SSL_CLIENT_AUTH=need): só entra quem tem um certificado da nossa CA. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.ssl.enabled=true", "SERVER_SSL_CLIENT_AUTH=need"})
@ActiveProfiles("test")
class RestMutualTlsTest {

    private static final String PASSWORD = "so-para-teste";

    @TempDir
    static Path dir;

    @Value("${local.server.port}")
    private int port;

    @DynamicPropertySource
    static void certificates(DynamicPropertyRegistry registry) throws Exception {
        keytool("-genkeypair", "-alias", "aisafe", "-keyalg", "RSA", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost", "-keystore", "keystore.p12");
        keytool("-exportcert", "-alias", "aisafe", "-keystore", "keystore.p12", "-file", "cert.der");
        keytool("-importcert", "-noprompt", "-alias", "aisafe", "-file", "cert.der", "-keystore", "truststore.p12");
        registry.add("SERVER_SSL_KEYSTORE", () -> dir.resolve("keystore.p12").toUri().toString());
        registry.add("AISAFE_TLS_TRUSTSTORE", () -> dir.resolve("truststore.p12").toUri().toString());
        registry.add("AISAFE_KEYSTORE_PASSWORD", () -> PASSWORD);
    }

    private static void keytool(String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "keytool").toString()));
        command.addAll(List.of(args));
        command.addAll(List.of("-storetype", "PKCS12", "-storepass", PASSWORD));
        Process process = new ProcessBuilder(command).directory(dir.toFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertEquals(0, process.waitFor(), "keytool falhou");
    }

    private static KeyStore load(String file) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(dir.resolve(file))) {
            store.load(in, PASSWORD.toCharArray());
        }
        return store;
    }

    private int get(KeyManager[] clientCertificate) throws Exception {
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(load("truststore.p12"));
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(clientCertificate, trust.getTrustManagers(), null);
        return HttpClient.newBuilder().sslContext(tls).build()
                .send(HttpRequest.newBuilder(URI.create("https://localhost:" + port + "/api/airports")).build(),
                        HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void clienteComCertificadoChegaAoServico() throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(load("keystore.p12"), PASSWORD.toCharArray());
        // 401: passou o TLS e só falta o token
        assertEquals(401, get(keys.getKeyManagers()));
    }

    @Test
    void clienteSemCertificadoERecusado() {
        assertThrows(IOException.class, () -> get(null));
    }
}

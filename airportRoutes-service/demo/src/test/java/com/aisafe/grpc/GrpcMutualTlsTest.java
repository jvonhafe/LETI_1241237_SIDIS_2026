package com.aisafe.grpc;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.TlsChannelCredentials;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** gRPC com TLS ligado (como em K8s) e AISAFE_SECURITY_MODE=legacy. Os certificados são gerados no teste. */
@SpringBootTest(properties = {"spring.grpc.server.enabled=true", "spring.grpc.server.port=0",
        "spring.grpc.server.ssl.enabled=true", "server.ssl.key-alias=aisafe",
        "aisafe.security.mode=legacy", "aisafe.jwt.secret=" + GrpcMutualTlsTest.SECRET})
@ActiveProfiles("test")
class GrpcMutualTlsTest {

    static final String SECRET = "segredo-de-teste-com-pelo-menos-32-bytes";
    private static final String PASSWORD = "so-para-teste";

    @TempDir
    static Path dir;

    @Autowired
    private GrpcServerLifecycle server;

    @DynamicPropertySource
    static void certificates(DynamicPropertyRegistry registry) throws Exception {
        keytool("-genkeypair", "-alias", "aisafe", "-keyalg", "RSA", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost", "-keystore", "keystore.p12");
        keytool("-exportcert", "-alias", "aisafe", "-keystore", "keystore.p12", "-file", "cert.der");
        keytool("-importcert", "-noprompt", "-alias", "aisafe", "-file", "cert.der", "-keystore", "truststore.p12");
        registry.add("server.ssl.key-store", () -> dir.resolve("keystore.p12").toUri().toString());
        registry.add("server.ssl.key-store-password", () -> PASSWORD);
        registry.add("aisafe.tls.truststore", () -> dir.resolve("truststore.p12").toUri().toString());
        registry.add("aisafe.tls.truststore-password", () -> PASSWORD);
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

    private static TlsChannelCredentials.Builder trustingServer() throws Exception {
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(load("truststore.p12"));
        return TlsChannelCredentials.newBuilder().trustManager(trust.getTrustManagers());
    }

    private Status.Code call(ChannelCredentials credentials) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .subject("atcc").claim("role", "ATCC").expirationTime(Date.from(Instant.now().plusSeconds(300))).build());
        jwt.sign(new MACSigner(SECRET));
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + jwt.serialize());

        ManagedChannel channel = Grpc.newChannelBuilderForAddress("localhost", server.getPort(), credentials).build();
        try {
            AirportRoutesGrpcServiceGrpc.newBlockingStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                    .getRouteDetails(RouteRequest.newBuilder().setRouteId(1).build());
            return Status.Code.OK;
        } catch (StatusRuntimeException e) {
            return e.getStatus().getCode();
        } finally {
            channel.shutdownNow();
        }
    }

    @Test
    void clienteComCertificadoChegaAoServico() throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(load("keystore.p12"), PASSWORD.toCharArray());
        // NOT_FOUND: passou TLS, token legacy e RBAC; a BD está vazia
        assertEquals(Status.Code.NOT_FOUND, call(trustingServer().keyManager(keys.getKeyManagers()).build()));
    }

    @Test
    void clienteSemCertificadoOuSemTlsERecusado() throws Exception {
        assertEquals(Status.Code.UNAVAILABLE, call(trustingServer().build()));
        assertEquals(Status.Code.UNAVAILABLE, call(InsecureChannelCredentials.create()));
    }
}

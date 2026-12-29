package com.aisafe.grpc;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import io.grpc.CallCredentials;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.security.KeyStore;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@Service
public class AirportRoutesGrpcClient {

    public record RouteDetailsResult(RouteDetailsResponse data, boolean stale) {}
    public record AirportStatusResult(AirportStatusResponse data, boolean stale) {}

    private final ManagedChannel channel;
    private final AirportRoutesGrpcServiceGrpc.AirportRoutesGrpcServiceBlockingStub blockingStub;

    // Cache local para Graceful Degradation (cenario F3 / indisponibilidade)
    private final Map<Long, RouteDetailsResponse> routeCache = new ConcurrentHashMap<>();
    private final Map<String, AirportStatusResponse> airportCache = new ConcurrentHashMap<>();

    public AirportRoutesGrpcClient(
            @Value("${airport-routes.grpc.target:localhost:9090}") String target,
            @Value("${airport-routes.grpc.tls-enabled:false}") boolean tlsEnabled,
            @Value("${aisafe.tls.truststore:classpath:aisafe-truststore.p12}") String truststorePath,
            @Value("${aisafe.tls.truststore-password:changeit-dev}") String truststorePassword,
            @Value("${server.ssl.key-store:classpath:aisafe-keystore.p12}") String keystorePath,
            @Value("${server.ssl.key-store-password:changeit-dev}") String keystorePassword,
            ResourceLoader resourceLoader) {

        if (tlsEnabled) {
            SslContext sslContext = buildMtlsContext(
                    truststorePath, truststorePassword,
                    keystorePath, keystorePassword,
                    resourceLoader
            );
            this.channel = NettyChannelBuilder.forTarget(target)
                    .sslContext(sslContext)
                    .build();
        } else {
            this.channel = ManagedChannelBuilder.forTarget(target)
                    .usePlaintext()
                    .build();
        }
        this.blockingStub = AirportRoutesGrpcServiceGrpc.newBlockingStub(this.channel);
    }

    private static SslContext buildMtlsContext(String truststorePath,
                                               String truststorePassword,
                                               String keystorePath,
                                               String keystorePassword,
                                               ResourceLoader resourceLoader) {
        try {
            KeyStore trustStore = loadPkcs12(truststorePath, truststorePassword, resourceLoader);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trustStore);

            KeyStore keyStore = loadPkcs12(keystorePath, keystorePassword, resourceLoader);
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(keyStore, keystorePassword.toCharArray());

            return GrpcSslContexts.configure(SslContextBuilder.forClient(), SslProvider.JDK)
                    .trustManager(tmf)
                    .keyManager(kmf)
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao configurar mTLS para gRPC airportRoutes", e);
        }
    }

    private static KeyStore loadPkcs12(String location, String password, ResourceLoader loader) throws Exception {
        String normalized = (location.startsWith("classpath:") || location.startsWith("file:"))
                ? location
                : "file:" + location;
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream is = loader.getResource(normalized).getInputStream()) {
            ks.load(is, password.toCharArray());
        }
        return ks;
    }

    @CircuitBreaker(name = "airportRoutesGrpc", fallbackMethod = "fallbackRouteDetails")
    @Retry(name = "airportRoutesGrpc")
    @TimeLimiter(name = "airportRoutesGrpc")
    public CompletableFuture<RouteDetailsResult> getRouteDetailsAsync(long routeId, String authHeader) {
        return CompletableFuture.supplyAsync(() -> {
            var stub = withAuthAndDeadline(authHeader);
            RouteDetailsResponse response = stub.getRouteDetails(
                    RouteRequest.newBuilder().setRouteId(routeId).build()
            );
            routeCache.put(routeId, response);
            return new RouteDetailsResult(response, false);
        });
    }

    public CompletableFuture<RouteDetailsResult> fallbackRouteDetails(long routeId, String authHeader, Throwable ex) {
        RouteDetailsResponse cached = routeCache.get(routeId);
        if (cached != null) {
            return CompletableFuture.completedFuture(new RouteDetailsResult(cached, true));
        }
        return CompletableFuture.failedFuture(
                new RuntimeException("airportRoutes-service indisponivel e sem cache para rota " + routeId, ex)
        );
    }

    @CircuitBreaker(name = "airportRoutesGrpc", fallbackMethod = "fallbackAirportStatus")
    @Retry(name = "airportRoutesGrpc")
    @TimeLimiter(name = "airportRoutesGrpc")
    public CompletableFuture<AirportStatusResult> checkAirportOperationalAsync(String iataCode, String authHeader) {
        return CompletableFuture.supplyAsync(() -> {
            var stub = withAuthAndDeadline(authHeader);
            AirportStatusResponse response = stub.checkAirportOperational(
                    AirportRequest.newBuilder().setIataCode(iataCode).build()
            );
            airportCache.put(iataCode, response);
            return new AirportStatusResult(response, false);
        });
    }

    public CompletableFuture<AirportStatusResult> fallbackAirportStatus(String iataCode, String authHeader, Throwable ex) {
        AirportStatusResponse cached = airportCache.get(iataCode);
        if (cached != null) {
            return CompletableFuture.completedFuture(new AirportStatusResult(cached, true));
        }
        return CompletableFuture.failedFuture(
                new RuntimeException("airportRoutes-service indisponivel e sem cache para aeroporto " + iataCode, ex)
        );
    }

    private AirportRoutesGrpcServiceGrpc.AirportRoutesGrpcServiceBlockingStub withAuthAndDeadline(String authHeader) {
        var stub = blockingStub.withDeadlineAfter(950, TimeUnit.MILLISECONDS);
        if (authHeader != null && !authHeader.isBlank()) {
            String tokenValue = authHeader.startsWith("Bearer ") ? authHeader : "Bearer " + authHeader;
            stub = stub.withCallCredentials(new BearerTokenCredentials(tokenValue));
        }
        return stub;
    }

    @PreDestroy
    public void shutdown() {
        channel.shutdown();
    }

    private static class BearerTokenCredentials extends CallCredentials {
        private static final Metadata.Key<String> AUTHORIZATION_KEY =
                Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
        private final String token;

        BearerTokenCredentials(String token) {
            this.token = token;
        }

        @Override
        public void applyRequestMetadata(RequestInfo requestInfo, Executor appExecutor, MetadataApplier applier) {
            appExecutor.execute(() -> {
                Metadata headers = new Metadata();
                headers.put(AUTHORIZATION_KEY, token);
                applier.apply(headers);
            });
        }
    }
}
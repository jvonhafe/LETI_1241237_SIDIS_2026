import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Carga REST + gRPC com mTLS e token do Keycloak. Corre dentro do cluster (ver load.sh), sem bibliotecas externas.
 * Argumentos: hpa &lt;pedidos/s&gt;  (1 min a subir, 3 min constante) ou steady &lt;pedidos/s&gt; &lt;segundos&gt;.
 */
public class LoadTest {

    private static final String SERVICE = "https://airport-routes-service";
    private static final String[] PATHS = {"/api/routes/active/sorted", "/api/airports", "/api/airports/OPO"};
    private static final int GRPC_PER_SECOND = 10;
    /** CheckAirportOperational{iata_code: "OPO"}: 5 bytes de cabeçalho gRPC (sem compressão, tamanho 5) + protobuf. */
    private static final byte[] GRPC_BODY = {0, 0, 0, 0, 5, 0x0A, 3, 'O', 'P', 'O'};

    /** Resultados de um protocolo. A latência conta desde a hora a que o pedido devia ter saído. */
    private static final class Stats {
        final Queue<Long> latencies = new ConcurrentLinkedQueue<>();
        final Map<String, AtomicInteger> errors = new TreeMap<>();
        final Semaphore inFlight = new Semaphore(200);

        synchronized void error(String reason) {
            errors.computeIfAbsent(reason, r -> new AtomicInteger()).incrementAndGet();
        }

        void print(String name, double seconds) {
            long[] ok = latencies.stream().mapToLong(Long::longValue).sorted().toArray();
            int failed = errors.values().stream().mapToInt(AtomicInteger::get).sum();
            System.out.printf("%s: %d pedidos (%.1f/s), sucesso %.3f%%, erros %s%n", name, ok.length + failed,
                    (ok.length + failed) / seconds, 100.0 * ok.length / Math.max(1, ok.length + failed), errors);
            if (ok.length > 0) {
                System.out.printf("%s: p50 %.0f ms, p95 %.0f ms, p99 %.0f ms, max %.0f ms%n", name,
                        at(ok, .50), at(ok, .95), at(ok, .99), at(ok, 1));
            }
        }

        private static double at(long[] sorted, double quantile) {
            return sorted[Math.max(0, (int) Math.ceil(quantile * sorted.length) - 1)] / 1e6;
        }
    }

    public static void main(String[] args) throws Exception {
        boolean ramp = args[0].equals("hpa");
        double rate = Double.parseDouble(args[1]);
        double seconds = ramp ? 240 : Double.parseDouble(args[2]);

        SSLContext tls = tls();
        HttpClient http1 = HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
        HttpClient http2 = HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_2)
                .connectTimeout(Duration.ofSeconds(5)).build();
        String token = "Bearer " + token(http1);

        Stats rest = new Stats();
        Stats grpc = new Stats();
        HttpRequest rpc = HttpRequest.newBuilder(URI.create(SERVICE
                        + ":9090/aisafe.airportroutes.v1.AirportRoutesGrpcService/CheckAirportOperational"))
                .header("content-type", "application/grpc").header("te", "trailers").header("authorization", token)
                .timeout(Duration.ofSeconds(10)).POST(BodyPublishers.ofByteArray(GRPC_BODY)).build();

        long start = System.nanoTime();
        double restDue = 0;
        double grpcDue = 0;
        int n = 0;
        while (true) {
            double now = (System.nanoTime() - start) / 1e9;
            if (now >= seconds) {
                break;
            }
            while (restDue <= now) {
                HttpRequest get = HttpRequest.newBuilder(URI.create(SERVICE + ":8091" + PATHS[n++ % PATHS.length]))
                        .header("authorization", token).timeout(Duration.ofSeconds(10)).build();
                send(http1, get, rest, start + (long) (restDue * 1e9), r -> r.statusCode() == 200);
                restDue += 1 / (ramp ? Math.max(5, rate * Math.min(1, restDue / 60)) : rate);
            }
            while (grpcDue <= now) {
                // Um erro gRPC também responde HTTP 200, mas sem mensagem no corpo
                send(http2, rpc, grpc, start + (long) (grpcDue * 1e9), r -> r.statusCode() == 200 && r.body().length > 5);
                grpcDue += 1.0 / GRPC_PER_SECOND;
            }
            Thread.sleep(1);
        }
        rest.inFlight.tryAcquire(200, 15, TimeUnit.SECONDS);
        grpc.inFlight.tryAcquire(200, 15, TimeUnit.SECONDS);
        rest.print("REST", seconds);
        grpc.print("gRPC", seconds);
        System.exit(0);
    }

    private static void send(HttpClient client, HttpRequest request, Stats stats, long due, Predicate<HttpResponse<byte[]>> ok) {
        if (!stats.inFlight.tryAcquire()) {
            stats.error("não enviado: 200 pedidos pendentes");
            return;
        }
        client.sendAsync(request, BodyHandlers.ofByteArray()).whenComplete((response, failure) -> {
            if (failure != null) {
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                stats.error(cause.getClass().getSimpleName());
            } else if (!ok.test(response)) {
                stats.error("resposta " + response.statusCode());
            } else {
                stats.latencies.add(System.nanoTime() - due);
            }
            stats.inFlight.release();
        });
    }

    private static SSLContext tls() throws Exception {
        char[] password = System.getenv("KEYSTORE_PASSWORD").toCharArray();
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(load("/tls/keystore.p12", password), password);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(load("/tls/truststore.p12", password));
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
        return context;
    }

    private static KeyStore load(String file, char[] password) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(Path.of(file))) {
            store.load(in, password);
        }
        return store;
    }

    private static String token(HttpClient http) throws Exception {
        String form = "grant_type=password&client_id=aisafe-cli&username=planner&password=" + System.getenv("USER_PASSWORD");
        String body = http.send(HttpRequest.newBuilder(
                        URI.create("https://keycloak:8443/realms/aisafe/protocol/openid-connect/token"))
                .header("content-type", "application/x-www-form-urlencoded").POST(BodyPublishers.ofString(form)).build(),
                BodyHandlers.ofString()).body();
        Matcher token = Pattern.compile("\"access_token\":\"([^\"]+)\"").matcher(body);
        if (!token.find()) {
            throw new IllegalStateException("O Keycloak não devolveu token: " + body);
        }
        return token.group(1);
    }
}

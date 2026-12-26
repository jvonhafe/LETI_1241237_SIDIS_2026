import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Testa o passo T2 no cluster local, no papel do orquestrador (pela API do RabbitMQ). Correr com ./t2.sh:
 * slots = 30 reservas para 2 slots; f3 = serviço a 0 réplicas durante 120 s, com um comando por segundo.
 */
public class T2Test {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String AUTH = "Basic " + Base64.getEncoder().encodeToString(
            ("airport_routes:" + System.getenv("MQ_PASSWORD")).getBytes(StandardCharsets.UTF_8));
    /** O payload vem como texto dentro do JSON da API, por isso com as aspas precedidas de barra. */
    private static final Pattern REPLY = Pattern.compile("\\\\\"commandMessageId\\\\\":\\\\\"([^\\\\]+)\\\\\".*?"
            + "\\\\\"status\\\\\":\\\\\"(\\w+)\\\\\",\\\\\"reasonCode\\\\\":(?:null|\\\\\"(\\w+)\\\\\")");

    private final Map<String, String> replies = new TreeMap<>();
    private long lastReply;

    public static void main(String[] args) throws Exception {
        boolean ok = args[0].equals("f3") ? new T2Test().f3() : new T2Test().slots();
        System.out.println(ok ? "OK" : "FALHA");
        System.exit(ok ? 0 : 1);
    }

    private boolean slots() throws Exception {
        String route = routeId("FNC", "LIS");
        Set<String> sent = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            sent.add(reserve(route, baseHour()));
        }
        collect(sent, 40);
        System.out.println("respostas: " + replies.size() + " de 30; " + summary());
        return summary().equals(Map.of("APPROVED", 2, "SLOT_UNAVAILABLE", 28));
    }

    private boolean f3() throws Exception {
        String route = routeId("OPO", "LIS");
        Instant noon = baseHour().truncatedTo(ChronoUnit.DAYS).plus(12, ChronoUnit.HOURS);
        run("kubectl", "scale", "deploy/airport-routes-service", "--replicas=0");
        run("kubectl", "wait", "--for=delete", "pod", "-l", "app=airport-routes-service", "--timeout=60s");
        long down = System.nanoTime();
        System.out.println(LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + " serviço em baixo");
        Set<String> sent = new HashSet<>();
        for (int i = 0; i < 120; i++) {
            sent.add(reserve(route, noon.plus(i, ChronoUnit.DAYS)));
            Thread.sleep(Math.max(0, (i + 1) * 1000L - (System.nanoTime() - down) / 1_000_000));
        }
        String queues = run("kubectl", "exec", "deploy/rabbitmq", "--", "rabbitmqctl", "-q", "list_queues", "name", "messages");
        long restore = System.nanoTime();
        run("kubectl", "scale", "deploy/airport-routes-service", "--replicas=2");
        System.out.printf("%s a repor após %.0f s; enviados %d; na fila: %s%n", LocalTime.now().truncatedTo(ChronoUnit.SECONDS),
                (restore - down) / 1e9, sent.size(),
                queues.lines().filter(l -> l.startsWith("sfo.t2.reserve")).findFirst().orElse("?").replaceAll("\\s+", " "));
        collect(sent, 180);
        System.out.println("respostas: " + replies.size() + " de " + sent.size() + "; " + summary());
        System.out.printf("última resposta %.1f s depois da ordem de repor%n", (lastReply - restore) / 1e9);
        return replies.keySet().equals(sent);
    }

    /** Uma hora diferente em cada execução, para os slots estarem livres. */
    private final Instant base = Instant.parse("2027-01-01T00:00:00Z")
            .plus(Instant.now().getEpochSecond() % 200_000, ChronoUnit.HOURS);

    private Instant baseHour() {
        return base;
    }

    private String reserve(String routeId, Instant departure) throws Exception {
        String id = UUID.randomUUID().toString();
        String command = """
                {"messageId":"%s","sagaId":"%s","flightReference":"TP1","routeId":%s,"aircraftCategory":"CAT_II","departureTimeUtc":"%s"}"""
                .formatted(id, UUID.randomUUID(), routeId, departure);
        String result = post("/exchanges/%2F/aisafe.saga.exchange/publish", """
                {"properties":{"content_type":"application/json","delivery_mode":2},"routing_key":"sfo.t2.reserve",
                 "payload":"%s","payload_encoding":"string"}""".formatted(command.replace("\"", "\\\"")));
        if (!result.contains("\"routed\":true")) {
            throw new IOException("Comando não entregue à fila: " + result);
        }
        return id;
    }

    private void collect(Set<String> sent, int seconds) throws Exception {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (replies.size() < sent.size() && System.nanoTime() < end) {
            Matcher reply = REPLY.matcher(post("/queues/%2F/sfo.t2.replies/get",
                    "{\"count\":200,\"ackmode\":\"ack_requeue_false\",\"encoding\":\"auto\"}"));
            while (reply.find()) {
                if (sent.contains(reply.group(1))) {
                    replies.put(reply.group(1), reply.group(3) == null ? reply.group(2) : reply.group(3));
                    lastReply = System.nanoTime();
                }
            }
            Thread.sleep(200);
        }
    }

    private Map<String, Integer> summary() {
        Map<String, Integer> count = new TreeMap<>();
        replies.values().forEach(r -> count.merge(r, 1, Integer::sum));
        return count;
    }

    private static String routeId(String origin, String destination) throws Exception {
        return run("kubectl", "exec", "deploy/airport-routes-db", "--", "psql", "-U", "airport_routes", "-d", "airport_routes",
                "-Atc", "select id from route_read_model where origin_iata='" + origin + "' and destination_iata='" + destination + "'");
    }

    private static String post(String path, String body) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:31672/api" + path))
                .header("authorization", AUTH).header("content-type", "application/json")
                .POST(BodyPublishers.ofString(body)).build(), BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException(path + ": " + response.statusCode() + " " + response.body());
        }
        return response.body();
    }

    private static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(new ArrayList<>(List.of(command))).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (process.waitFor() != 0) {
            throw new IOException("Falhou: " + String.join(" ", command));
        }
        return output;
    }
}

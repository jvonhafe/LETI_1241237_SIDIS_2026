package com.aisafe.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Actuator na porta de gestão separada (como em K8s) e formato JSON dos logs, com HTTP real. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Value("${local.server.port}")
    private int port;

    @Value("${local.management.port}")
    private int managementPort;

    private static HttpResponse<String> call(int port, String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01").build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Espera pela linha de log: a auditoria é escrita já depois de o cliente receber a resposta. */
    private static JsonNode logLine(CapturedOutput output, String text) throws Exception {
        for (int i = 0; i < 50; i++) {
            for (String line : output.getOut().split("\\R")) {
                if (line.contains(text)) {
                    return JsonMapper.shared().readTree(line);
                }
            }
            Thread.sleep(100);
        }
        return fail("linha de log não encontrada: " + text);
    }

    @Test
    void probesEPrometheusNaoPrecisamDeToken() throws Exception {
        assertEquals(200, call(managementPort, "/actuator/health/liveness").statusCode());
        // Sem RabbitMQ o readiness fica DOWN (503), mas nunca bloqueado pela segurança
        assertEquals(503, call(managementPort, "/actuator/health/readiness").statusCode());
        HttpResponse<String> prometheus = call(managementPort, "/actuator/prometheus");
        assertEquals(200, prometheus.statusCode());
        assertTrue(prometheus.body().contains("jvm_memory_used_bytes"));
    }

    @Test
    void outrosEndpointsDoActuatorExigemToken() throws Exception {
        assertEquals(401, call(managementPort, "/actuator/metrics").statusCode());
    }

    @Test
    void auditoriaSaiEmJsonComTraceId(CapturedOutput output) throws Exception {
        assertEquals(401, call(port, "/api/routes/auditoria-json").statusCode());

        JsonNode log = logLine(output, "path=/api/routes/auditoria-json");
        Instant.from(DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(log.get("timestamp").asString()));
        assertEquals("INFO", log.get("level").asString());
        assertEquals("airport-routes-service", log.get("service").asString());
        assertEquals("AUDIT", log.get("logger").asString());
        assertTrue(log.get("message").asString().contains("outcome=DENIED"));
        assertEquals(TRACE_ID, log.get("traceId").asString(), "deve continuar o trace de quem chamou");
        assertTrue(log.get("spanId").asString().matches("[0-9a-f]{16}"));
    }

    @Test
    void sagaIdDoMdcSaiComoCampoJson(CapturedOutput output) throws Exception {
        MDC.put("sagaId", "saga-42");
        try {
            LoggerFactory.getLogger(ObservabilityTest.class).info("passo da saga \"T2\"\nsegunda linha");
        } finally {
            MDC.remove("sagaId");
        }
        JsonNode log = logLine(output, "passo da saga");
        assertEquals("saga-42", log.get("sagaId").asString());
        assertEquals("passo da saga \"T2\"\nsegunda linha", log.get("message").asString());
        assertFalse(log.has("@timestamp"));
    }
}

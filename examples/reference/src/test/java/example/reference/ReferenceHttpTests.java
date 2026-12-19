package example.reference;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import incognito.Detector;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureMetrics
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.incognito.onnx.enabled=false", "spring.incognito.metrics.enabled=true",
                "management.metrics.distribution.percentiles-histogram.incognito.detection=true"})
class ReferenceHttpTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class SyntheticDetections {
        @Bean
        Detector detector() {
            return text -> switch (text) {
                case "desk1@example.org" -> throw new RejectedExecutionException(text);
                case "desk2@example.org" -> throw new IllegalStateException(text);
                case "desk3@example.org" -> List.of(new Detector.Hit("PERSON", 0, text.length()));
                default -> List.of(new Detector.Hit("EMAIL", 0, text.length()));
            };
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    MeterRegistry metrics;

    @Test
    void sendsOnlyApprovedTokensAndEmitsTwoEvents() throws Exception {
        double before = dispatches();
        var reply = post("/chat", "desk1234@example.org");
        assertThat(reply.statusCode()).isEqualTo(200);
        assertThat(reply.body()).isEqualTo("OK");
        var stream = post("/stream", "desk5678@example.org");
        assertThat(stream.statusCode()).isEqualTo(200);
        assertThat(stream.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/event-stream");
        assertThat(stream.body().replace("\r\n", "\n")).matches("data: ?O\n\ndata: ?K\n\n");
        assertThat(dispatches()).isEqualTo(before + 2);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void refusesOverloadBeforeCommittingAStreamAndCanRecover(CapturedOutput output) throws Exception {
        double before = dispatches();
        for (var path : List.of("/chat", "/stream")) {
            for (var input : List.of("desk1@example.org", "desk2@example.org")) {
                var reply = post(path, input);
                assertThat(reply.statusCode()).isEqualTo(503);
                assertThat(reply.body()).isEmpty();
            }
            assertThat(post(path, "desk3@example.org").statusCode()).isEqualTo(422);
            assertThat(post(path, "desk4@example.org extra").statusCode()).isEqualTo(422);
            assertThat(post(path, "desk12345678901@example.org").statusCode()).isEqualTo(422);
            assertThat(post(path, "<EMAIL:" + "a".repeat(32) + ">").statusCode()).isEqualTo(422);
            assertThat(post(path, "a".repeat(65)).statusCode()).isEqualTo(413);
        }
        assertThat(dispatches()).isEqualTo(before);
        assertThat(post("/chat", "desk4@example.org").statusCode()).isEqualTo(200);
        assertThat(dispatches()).isEqualTo(before + 1);
        assertThat(output.getAll()).doesNotContain("@example.org", "<EMAIL:");
    }

    @Test
    void exposesAggregateMetricsOnLoopback() throws Exception {
        var health = send(request("/actuator/health").GET());
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"UP\"");
        assertThat(post("/chat", "desk42@example.org").statusCode()).isEqualTo(200);
        var scrape = send(request("/actuator/prometheus").GET());
        assertThat(scrape.statusCode()).isEqualTo(200);
        assertThat(scrape.body()).contains("reference_model_dispatches_total", "incognito_detection_seconds_count",
                        "incognito_detection_seconds_bucket", "incognito_detection_spans_total")
                .doesNotContain("@example.org", "<EMAIL:");
        assertThat(send(request("/actuator/env").GET()).statusCode()).isEqualTo(404);
    }

    private double dispatches() {
        return metrics.get("reference.model.dispatches").counter().count();
    }

    private HttpResponse<String> post(String path, String text) throws Exception {
        return send(request(path).header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString(text)));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}

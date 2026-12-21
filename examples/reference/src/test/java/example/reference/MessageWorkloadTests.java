package example.reference;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import incognito.Detector;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureMetrics
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.profiles.active=messages", "incognito.onnx.enabled=false",
                "reference.messages.fixture=src/test/resources/mixed/pt.txt"})
class MessageWorkloadTests {

    private static final Pattern MARK = Pattern.compile("⟦([A-Z][A-Z0-9_]{0,47}):([^⟦⟧]+)⟧");
    private static final Path FIXTURE = Path.of("src/test/resources/mixed/pt.txt");
    private static final String REFUSED_PREFIX = "Sou ";

    record Message(int line, String text, List<Detector.Hit> hits) {

        static Message parse(int line, String annotated) {
            var text = new StringBuilder();
            var hits = new ArrayList<Detector.Hit>();
            Matcher marks = MARK.matcher(annotated);
            int copied = 0;
            while (marks.find()) {
                text.append(annotated, copied, marks.start());
                int start = text.length();
                text.append(marks.group(2));
                hits.add(new Detector.Hit(marks.group(1), start, text.length()));
                copied = marks.end();
            }
            text.append(annotated.substring(copied));
            return new Message(line, text.toString(), hits);
        }

        boolean medium() {
            return text.split("\\s+").length >= 30;
        }
    }

    static List<Message> messages() throws IOException {
        var lines = Files.readAllLines(FIXTURE);
        var result = new ArrayList<Message>();
        for (int i = 0; i < lines.size(); i++) {
            result.add(Message.parse(i + 1, lines.get(i)));
        }
        return result;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureDetections {
        @Bean
        Detector detector() throws IOException {
            var known = messages();
            return text -> {
                if (text.equals("desk9@example.org")) {
                    throw new RejectedExecutionException(text);
                }
                if (text.startsWith("desk")) {
                    return List.of(new Detector.Hit("EMAIL", 0, text.length()));
                }
                return known.stream().filter(message -> message.text().equals(text)).findFirst()
                        .map(message -> message.text().startsWith(REFUSED_PREFIX)
                                ? message.hits().subList(1, message.hits().size()) : message.hits())
                        .orElse(List.of());
            };
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    MeterRegistry metrics;

    @Test
    void protectsEveryMediumAndLongMessageOnBothEndpoints() throws Exception {
        double before = dispatches();
        int sent = 0;
        for (var message : messages()) {
            if (!message.medium() || message.text().startsWith(REFUSED_PREFIX)) {
                continue;
            }
            var reply = post("/messages/chat", message.text());
            assertThat(reply.statusCode()).isEqualTo(200);
            assertThat(reply.body()).isEqualTo("OK:" + message.line());
            var stream = post("/messages/stream", message.text());
            assertThat(stream.statusCode()).isEqualTo(200);
            assertThat(stream.body().replace("\r\n", "\n")).matches("data: ?O\n\ndata: ?K:" + message.line() + "\n\n");
            sent += 2;
        }
        assertThat(sent).isGreaterThan(10);
        assertThat(dispatches()).isEqualTo(before + sent);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void refusesBeforeTheModelAndNeverLogsMessages(CapturedOutput output) throws Exception {
        double before = dispatches();
        var incomplete = messages().stream().filter(message -> message.text().startsWith(REFUSED_PREFIX)).findFirst()
                .orElseThrow();
        for (var path : List.of("/messages/chat", "/messages/stream")) {
            assertThat(post(path, incomplete.text()).statusCode()).isEqualTo(422);
            assertThat(post(path, "Texto sem nenhuma detecção conhecida").statusCode()).isEqualTo(422);
            assertThat(post(path, "desk9@example.org").statusCode()).isEqualTo(503);
            assertThat(post(path, "a".repeat(16 * 1024 + 1)).statusCode()).isEqualTo(413);
        }
        assertThat(dispatches()).isEqualTo(before);
        assertThat(output.getAll()).doesNotContain("@example.org", "<EMAIL:", "Texto sem nenhuma");
    }

    @Test
    void keepsTheEmailEndpointNarrow() throws Exception {
        double before = dispatches();
        var reply = post("/chat", "desk1234@example.org");
        assertThat(reply.statusCode()).isEqualTo(200);
        assertThat(reply.body()).isEqualTo("OK");
        assertThat(post("/chat", "desk4@example.org extra").statusCode()).isEqualTo(422);
        assertThat(post("/chat", messages().get(9).text()).statusCode()).isEqualTo(413);
        assertThat(dispatches()).isEqualTo(before + 1);
    }

    private double dispatches() {
        return metrics.get("reference.model.dispatches").counter().count();
    }

    private HttpResponse<String> post(String path, String text) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "text/plain; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(text)).build();
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}

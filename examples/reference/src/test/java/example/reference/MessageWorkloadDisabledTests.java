package example.reference;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureMetrics
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"incognito.onnx.enabled=false"})
class MessageWorkloadDisabledTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class EmailDetections {
        @Bean
        Detector detector() {
            return text -> List.of(new Detector.Hit("EMAIL", 0, text.length()));
        }
    }

    @LocalServerPort
    int port;

    @Test
    void doesNotExposeMessageEndpointsUnlessTheProfileIsSelected() throws Exception {
        assertThat(post("/messages/chat", "desk1@example.org").statusCode()).isEqualTo(404);
        assertThat(post("/messages/stream", "desk1@example.org").statusCode()).isEqualTo(404);
        assertThat(post("/chat", "desk1@example.org").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> post(String path, String text) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(text)).build();
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}

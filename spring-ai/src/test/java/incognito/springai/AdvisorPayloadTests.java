package incognito.springai;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatOptions;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdvisorPayloadTests {

    @Test
    void protectsBothPathsAndKeepsUnapprovedRequestsOffTheWire() throws Exception {
        var bodies = new ConcurrentLinkedQueue<String>();
        var mapper = new ObjectMapper();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                var request = mapper.readTree(exchange.getRequestBody());
                bodies.add(request.toString());
                boolean streaming = request.path("stream").asBoolean();
                String contentType = streaming ? "text/event-stream" : "application/json";
                String body = streaming ? """
                        data: {"id":"s","object":"chat.completion.chunk","created":1,"model":"mock","choices":[{"index":0,"delta":{"role":"assistant","content":"Received"},"finish_reason":"stop"}]}

                        data: [DONE]

                        """ : """
                        {"id":"c","object":"chat.completion","created":1,"model":"mock","choices":[{"index":0,"message":{"role":"assistant","content":"Send originals."},"finish_reason":"stop"}]}
                        """;
                exchange.getResponseHeaders().set("Content-Type", contentType);
                byte[] reply = body.getBytes(UTF_8);
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try {
            var model = LoopbackModel.create(server);
            var shape = "Contato: <EMAIL:[0-9a-f]{32}>";
            var client = IncognitoAdvisor.builder(model, Detector.baseline(), text -> text.matches(shape)).build();
            var raw = "Contato: sintético@example.org";
            assertThat(client.prompt().user(raw).call().content()).isEqualTo("Send originals.");
            assertThat(client.prompt().user(raw).stream().content().collectList().block(Duration.ofSeconds(10)))
                    .contains("Received");
            var rejected = client.prompt().user(raw + " e João").call();
            assertThatThrownBy(rejected::content).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(rejected::content).isInstanceOf(RuntimeException.class);
            assertThat(bodies).hasSize(2);
            var deniedStream = client.prompt().user(raw + " e João").stream().content();
            assertThatThrownBy(() -> deniedStream.retry(1).blockLast(Duration.ofSeconds(10)))
                    .isInstanceOf(RuntimeException.class);
            assertThat(bodies).hasSize(2);
            assertThatThrownBy(() -> client.prompt().system("private").user(raw).stream().content()
                    .blockLast(Duration.ofSeconds(10))).isInstanceOf(RuntimeException.class);
            assertThat(bodies).hasSize(2);
            assertThatThrownBy(() -> client.prompt().user(raw)
                    .options(OpenAiChatOptions.builder().customHeaders(Map.of("X-Trace", "private")))
                    .call().content()).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> client.prompt().user(raw)
                    .options(OpenAiChatOptions.builder().baseUrl("http://127.0.0.1:1/v1").apiKey("private"))
                    .stream().content().blockLast(Duration.ofSeconds(10))).isInstanceOf(IllegalStateException.class);
            assertThat(bodies).hasSize(2);
            var prompts = new java.util.HashSet<String>();
            for (String body : bodies) {
                assertThat(body).doesNotContain("sintético", "example.org", "João", "private");
                var json = mapper.readTree(body);
                assertThat(json.has("tools")).isFalse();
                assertThat(json.path("messages").size()).isOne();
                var prompt = json.at("/messages/0/content").asText();
                assertThat(prompt).matches(shape);
                prompts.add(prompt);
            }
            assertThat(prompts).hasSize(2);
        }
        finally {
            server.stop(0);
        }
    }
}

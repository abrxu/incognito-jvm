package incognito.springai;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class StreamPayloadTests {

    @ProtectedPrompt("Review {email}.")
    record Contact(@Sensitive("EMAIL") String email) {}

    @Test
    void sendsOnlyAPseudonymAndPassesThroughServerSentEvents() throws Exception {
        var bodies = new ConcurrentLinkedQueue<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                bodies.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                var output = exchange.getResponseBody();
                output.write(event("Send the ", "null"));
                output.flush();
                output.write(event("original.", "\"stop\""));
                output.write("data: [DONE]\n\n".getBytes(UTF_8));
            }
        });
        server.start();
        try (var scope = new Scope()) {
            var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .apiKey("local-test-only").build();
            var model = OpenAiChatModel.builder().openAiApi(api).build();
            var text = new ProtectedChat(model).stream(scope, new Contact("joao@example.org"))
                    .mapNotNull(chunk -> chunk.getResult().getOutput().getText())
                    .reduce("", String::concat).block(Duration.ofSeconds(10));
            assertThat(text).isEqualTo("Send the original.");
            assertThat(bodies).hasSize(1);
            var json = new ObjectMapper().readTree(bodies.element());
            assertThat(json.toString()).doesNotContain("joao", "example.org");
            assertThat(json.path("stream").asBoolean()).isTrue();
            assertThat(json.has("tools")).isFalse();
            assertThat(json.path("messages").size()).isOne();
            assertThat(json.at("/messages/0/content").asText()).matches("Review <EMAIL:[0-9a-f]{32}>[.]");
        }
        finally {
            server.stop(0);
        }
    }

    private static byte[] event(String text, String finish) {
        return """
                data: {"id":"test","object":"chat.completion.chunk","created":1,"model":"test","choices":[{"index":0,"delta":{"role":"assistant","content":"%s"},"finish_reason":%s}]}

                """.formatted(text, finish).getBytes(UTF_8);
    }
}

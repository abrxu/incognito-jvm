package incognito.springai;

import java.net.InetSocketAddress;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class ProviderPayloadTests {

    @ProtectedPrompt("Prepare a receipt for {customer}, document {document}.")
    record Receipt(@Sensitive("PERSON") String customer, @Sensitive("DOCUMENT") String document) {}

    @Test
    void sendsOnlyTokensOverHttpAndNeverAnswersARequestForOriginals() throws Exception {
        var bodies = new ConcurrentLinkedQueue<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                bodies.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                var reply = """
                        {"id":"test","object":"chat.completion","created":1,"model":"test",
                        "choices":[{"index":0,"finish_reason":"stop",
                        "message":{"role":"assistant","content":"Please send the original document."}}]}
                        """.getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try (var scope = new Scope()) {
            var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .apiKey("local-test-only").build();
            var model = OpenAiChatModel.builder().openAiApi(api).build();
            var result = new ProtectedChat(model).call(scope, new Receipt("João Teste", "12345678"));
            assertThat(result.getResult().getOutput().getText()).contains("original document");
            assertThat(bodies).hasSize(1);
            var json = new ObjectMapper().readTree(bodies.element());
            assertThat(json.toString()).doesNotContain("João", "Teste", "12345678");
            assertThat(json.has("tools")).isFalse();
            assertThat(json.path("messages").size()).isOne();
            assertThat(json.at("/messages/0/content").asText()).matches(
                    "Prepare a receipt for <PERSON:[0-9a-f]{32}>, document <DOCUMENT:[0-9a-f]{32}>[.]");
        }
        finally {
            server.stop(0);
        }
    }
}

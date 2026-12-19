package incognito.springai;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class StreamToolPayloadTests {

    @ProtectedPrompt("Check account for {person}.")
    record Request(@Sensitive("PERSON") String person) {}

    @ProtectedPrompt("Active. Contact {email}.")
    record Active(@Sensitive("EMAIL") String email) {}

    @Test
    void assemblesSplitToolArgumentsAndSendsOnlyProtectedDataInBothStreams() throws Exception {
        var requests = new ConcurrentLinkedQueue<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                var out = exchange.getResponseBody();
                if (requests.size() == 1) {
                    out.write(event("""
                            {"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function",
                            "function":{"name":"status","arguments":"{"}}]}
                            """, "null"));
                    out.flush();
                    out.write(event("""
                            {"tool_calls":[{"index":0,"function":{"arguments":"}"}}]}
                            """, "null"));
                    out.write(event("{}", "\"tool_calls\""));
                }
                else {
                    out.write(event("{\"role\":\"assistant\",\"content\":\"Act\"}", "null"));
                    out.flush();
                    out.write(event("{\"content\":\"ive\"}", "\"stop\""));
                }
                out.write("data: [DONE]\n\n".getBytes(UTF_8));
            }
        });
        server.start();
        try (var scope = new Scope()) {
            var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .apiKey("local-test-only").build();
            var tools = new ProtectedTools(OpenAiChatModel.builder().openAiApi(api).build());
            var reads = new AtomicInteger();
            var answer = tools.stream(scope, new Request("Alice"), "status", () -> {
                reads.incrementAndGet();
                return new Active("alice@example.org");
            }).mapNotNull(response -> response.getResult().getOutput().getText())
                    .reduce("", String::concat).block(Duration.ofSeconds(10));
            assertThat(answer).isEqualTo("Active");
            assertThat(reads.get()).isOne();
            assertThat(requests).hasSize(2);
            var mapper = new ObjectMapper();
            var first = mapper.readTree(requests.remove());
            var second = mapper.readTree(requests.remove());
            assertThat(first.path("stream").asBoolean()).isTrue();
            assertThat(second.path("stream").asBoolean()).isTrue();
            assertThat(first.at("/tools/0/function/name").asText()).isEqualTo("status");
            assertThat(first.toString() + second).doesNotContain("Alice", "alice@example.org");
            assertThat(second.has("tools")).isFalse();
            assertThat(second.at("/messages/0")).isEqualTo(first.at("/messages/0"));
            assertThat(second.at("/messages/1/tool_calls/0/function/arguments").asText()).isEqualTo("{}");
            assertThat(second.at("/messages/2/role").asText()).isEqualTo("tool");
            assertThat(second.at("/messages/2/content").asText()).contains("Active", "<EMAIL:");
        }
        finally {
            server.stop(0);
        }
    }

    private static byte[] event(String delta, String finish) {
        var choice = "{\"index\":0,\"delta\":" + delta.replace("\n", "") + ",\"finish_reason\":" + finish + "}";
        return """
                data: {"id":"test","object":"chat.completion.chunk","created":1,"model":"test","choices":[%s]}

                """.formatted(choice).getBytes(UTF_8);
    }
}

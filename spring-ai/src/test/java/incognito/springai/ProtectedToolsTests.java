package incognito.springai;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtectedToolsTests {

    @ProtectedPrompt("Check the current account for {person}.")
    public record Request(@Sensitive("PERSON") String person) {}

    @ProtectedPrompt("The account is active. Contact {email}.")
    public record Active(@Sensitive("EMAIL") String email) {}

    private static ChatResponse toolRequest(String name, String args) {
        var call = new AssistantMessage.ToolCall("id_1", "function", name, args);
        var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
        return new ChatResponse(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason("tool_calls").build())));
    }

    @Test
    void rejectsArgumentsAndUnregisteredToolsBeforeCallingLookup() {
        try (var scope = new Scope()) {
            for (var response : List.of(toolRequest("restore", "{}"),
                    toolRequest("status", " ".repeat(63) + "{}"), toolRequest("status", "{\"id\":1}"))) {
                var tools = new ProtectedTools(prompt -> response);
                assertThatThrownBy(() -> tools.call(scope, new Request("Alice"), "status", () -> {
                    throw new AssertionError("Unexpected execution");
                })).isInstanceOf(IllegalStateException.class);
            }
        }
    }

    @Test
    void rejectsTruncatedCalls() {
        var message = toolRequest("status", "{}").getResult().getOutput();
        var metadata = ChatGenerationMetadata.builder().finishReason("length").build();
        var tools = new ProtectedTools(prompt -> new ChatResponse(List.of(new Generation(message, metadata))));
        try (var scope = new Scope()) {
            assertThatThrownBy(() -> tools.call(scope, new Request("Alice"), "status", () -> {
                throw new AssertionError("Unexpected execution");
            })).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void doesNotLoopOrDiscloseFailures() {
        var count = new AtomicInteger();
        var tools = new ProtectedTools(prompt -> {
            count.incrementAndGet();
            return toolRequest("status", "{}");
        });
        try (var scope = new Scope()) {
            var request = new Request("Alice");
            assertThatThrownBy(() -> tools.call(scope, request, "status", () -> {
                throw new IllegalArgumentException("sensitive error");
            })).hasMessage("Local lookup or protection failed").hasNoCause();
            assertThat(count.get()).isOne();
            assertThatThrownBy(() -> tools.call(scope, request, "status", () -> new Active("test@example.org")))
                    .hasMessage("Tool budget exhausted");
            assertThat(count.get()).isEqualTo(3);
        }
    }

    @Test
    void protectsBothHttpBodiesAndExecutesOnlyOneRead() throws Exception {
        var requests = new ConcurrentLinkedQueue<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                String choice = requests.size() == 1 ? """
                        {"index":0,"finish_reason":"tool_calls","message":{"role":"assistant","content":"ignored",
                        "tool_calls":[{"id":"id_1","type":"function","function":{"name":"status","arguments":"  {  }  "}}]}}
                        """ : """
                        {"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"Active"}}
                        """;
                byte[] reply = ("""
                        {"id":"test","object":"chat.completion","created":1,"model":"test","choices":[%s]}
                        """.formatted(choice)).getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        server.start();
        try (var scope = new Scope()) {
            var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .apiKey("local-test-only").build();
            var tools = new ProtectedTools(OpenAiChatModel.builder().openAiApi(api).build());
            var reads = new AtomicInteger();
            var answer = tools.call(scope, new Request("Alice"), "status", () -> {
                reads.incrementAndGet();
                return new Active("alice@example.org");
            });
            assertThat(reads.get()).isOne();
            assertThat(answer.getResult().getOutput().getText()).isEqualTo("Active");
            assertThat(requests).hasSize(2);
            var mapper = new ObjectMapper();
            var first = mapper.readTree(requests.remove());
            var second = mapper.readTree(requests.remove());
            assertThat(first.at("/tools/0/function/name").asText()).isEqualTo("status");
            assertThat(first.toString() + second).doesNotContain("Alice", "alice@example.org", "ignored");
            assertThat(second.has("tools")).isFalse();
            assertThat(second.at("/messages/0")).isEqualTo(first.at("/messages/0"));
            assertThat(second.at("/messages/1/tool_calls/0/function/arguments").asText()).isEqualTo("{}");
            assertThat(second.at("/messages/2/role").asText()).isEqualTo("tool");
            assertThat(second.at("/messages/2/content").asText()).contains("active", "<EMAIL:");
        }
        finally {
            server.stop(0);
        }
    }
}

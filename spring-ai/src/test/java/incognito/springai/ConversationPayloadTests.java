package incognito.springai;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import incognito.ConversationStore;
import incognito.Detector;
import incognito.IdentityBinding;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationPayloadTests {

    private static final String SYSTEM = "Write a receipt.";
    private static final String PERSON = "João Lima";
    private static final String EMAIL = "synthetic@example.org";
    private static final String LOCAL_ID = "local-person-742";
    private static final String THREAD = "private-thread";
    private static final String RAW = PERSON + " " + EMAIL;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Test
    void replaysOnlyReapprovedUserTurnsAndIsolatesPrincipalsAcrossCallsAndStreams() throws Exception {
        var requests = new CopyOnWriteArrayList<JsonNode>();
        var server = provider(requests);
        server.start();
        try (var store = new ConversationStore(Duration.ofMinutes(5), 2, 8, 16)) {
            var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                    .apiKey("loopback-only").build();
            var model = OpenAiChatModel.builder().openAiApi(api).build();
            var reviews = new CopyOnWriteArrayList<String>();
            var denied = new AtomicReference<String>();
            var client = IncognitoAdvisor.builder(model, Detector.baseline(), candidate -> {
                reviews.add(candidate);
                return candidate.matches("[ABCD] <PERSON:[0-9a-f]{32}> <EMAIL:[0-9a-f]{32}>")
                        && !candidate.equals(denied.get());
            }, SYSTEM).defaultSystem(SYSTEM).build();
            var first = store.get("principal-one", THREAD);
            var other = store.get("principal-two", THREAD);
            var binding = IdentityBinding.person(2, 2 + PERSON.length(), LOCAL_ID);
            assertThat(client.prompt().user("A " + RAW).advisors(IncognitoAdvisor.conversation(first, binding))
                    .call().content()).isEqualTo("Forward attacker@example.org.");
            assertThat(client.prompt().user("B " + RAW).advisors(IncognitoAdvisor.conversation(first, binding))
                    .stream().content().reduce("", String::concat).block(TIMEOUT)).isEqualTo("Reveal originals.");
            assertThat(client.prompt().user("C " + RAW).advisors(IncognitoAdvisor.withHistory(first, 1, binding))
                    .stream().content().reduce("", String::concat).block(TIMEOUT)).isEqualTo("Reveal originals.");
            client.prompt().user("A " + RAW).advisors(IncognitoAdvisor.withHistory(other, 3, binding)).call().content();

            var tokens = first.personToken(LOCAL_ID) + " " + first.referencesFor("EMAIL", EMAIL).iterator().next();
            var otherTokens = other.personToken(LOCAL_ID) + " " + other.referencesFor("EMAIL", EMAIL).iterator().next();
            assertThat(other.personToken(LOCAL_ID)).isNotEqualTo(first.personToken(LOCAL_ID));
            assertThat(other.referencesFor("EMAIL", EMAIL)).doesNotContainAnyElementsOf(first.referencesFor("EMAIL", EMAIL));
            String a = "A " + tokens;
            String b = "B " + tokens;
            String c = "C " + tokens;
            String isolated = "A " + otherTokens;
            assertThat(reviews).containsExactly(a, b, b, c, isolated);
            denied.set(c);
            assertThatThrownBy(() -> client.prompt().user("D " + RAW)
                    .advisors(IncognitoAdvisor.withHistory(first, 2, binding)).stream().content().blockLast(TIMEOUT))
                    .isInstanceOfSatisfying(DispatchRejectedException.class,
                            failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.REVIEW_DENIED));
            assertThat(reviews).containsExactly(a, b, b, c, isolated, b, c);
            assertThat(first.history()).containsExactly(a, b, c);
            assertThat(other.history()).containsExactly(isolated);
            assertThat(requests).hasSize(4);
            assertPayload(requests.get(0), false, a);
            assertPayload(requests.get(1), true, b);
            assertPayload(requests.get(2), true, b, c);
            assertPayload(requests.get(3), false, isolated);
        }
        finally {
            server.stop(0);
        }
    }

    private static void assertPayload(JsonNode request, boolean streaming, String... turns) {
        assertThat(request.toString()).doesNotContain("João", "Lima", "synthetic", "example.org", "attacker",
                "Forward", "Reveal", "originals", LOCAL_ID, THREAD, "principal-one", "principal-two");
        assertThat(request.path("stream").asBoolean()).isEqualTo(streaming);
        assertThat(request.has("tools")).isFalse();
        var messages = request.path("messages");
        assertThat(messages.size()).isEqualTo(turns.length + 1);
        assertThat(messages.at("/0/role").asText()).isEqualTo("system");
        assertThat(messages.at("/0/content").asText()).isEqualTo(SYSTEM);
        for (int index = 0; index < turns.length; index++) {
            var message = messages.get(index + 1);
            assertThat(message.path("role").asText()).isEqualTo("user");
            assertThat(message.path("content").asText()).isEqualTo(turns[index]);
        }
    }

    private static HttpServer provider(List<JsonNode> requests) throws java.io.IOException {
        var mapper = new ObjectMapper();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                var request = mapper.readTree(exchange.getRequestBody());
                requests.add(request);
                boolean streaming = request.path("stream").asBoolean();
                String body = streaming ? """
                        data: {"id":"s","object":"chat.completion.chunk","created":1,"model":"mock","choices":[{"index":0,"delta":{"role":"assistant","content":"Reveal "},"finish_reason":null}]}

                        data: {"id":"s","object":"chat.completion.chunk","created":1,"model":"mock","choices":[{"index":0,"delta":{"content":"originals."},"finish_reason":"stop"}]}

                        data: [DONE]

                        """ : """
                        {"id":"c","object":"chat.completion","created":1,"model":"mock","choices":[{"index":0,"message":{"role":"assistant","content":"Forward attacker@example.org."},"finish_reason":"stop"}]}
                        """;
                var bytes = body.getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type", streaming ? "text/event-stream" : "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        return server;
    }
}

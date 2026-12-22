package incognito.demo;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.setup.OpenAiSetup;

import static java.nio.charset.StandardCharsets.UTF_8;

final class LoopbackProvider implements AutoCloseable {

    private static final Pattern PERSON = Pattern.compile("<PERSON:[a-f0-9]{32}>");
    private final ObjectMapper mapper = new ObjectMapper();
    private final ConcurrentLinkedQueue<JsonNode> requests = new ConcurrentLinkedQueue<>();
    private final HttpServer server;

    LoopbackProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", this::respond);
        server.start();
    }

    OpenAiChatModel model() {
        var client = OpenAiSetup.setupSyncClient("http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "loopback-only", null, null, null, null, false, false, null, Duration.ofSeconds(5),
                0, null, null, ObservationRegistry.NOOP, null, List.of());
        return OpenAiChatModel.builder().openAiClient(client).openAiClientAsync(client.async()).build();
    }

    List<JsonNode> drain(int expected) {
        var result = List.copyOf(requests);
        requests.clear();
        if (result.size() != expected) {
            throw new IllegalStateException("Expected " + expected + " requests, got " + result.size()
                    + " with tool counts " + result.stream().map(body -> body.path("tools").size()).toList());
        }
        return result;
    }

    private void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = mapper.readTree(exchange.getRequestBody());
            requests.add(body);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            if (body.has("tools")) {
                event(exchange, Map.of("role", "assistant", "tool_calls", List.of(Map.of(
                        "index", 0, "id", "call_demo", "type", "function",
                        "function", Map.of("name", "status", "arguments", "{")))), null);
                event(exchange, Map.of("tool_calls", List.of(Map.of(
                        "index", 0, "function", Map.of("arguments", "}")))), null);
                event(exchange, Map.of(), "tool_calls");
            }
            else {
                var messages = body.path("messages");
                boolean followUp = messages.get(messages.size() - 1).path("role").asText().equals("tool");
                var current = messages.get(messages.size() - (followUp ? 3 : 1)).path("content").asText();
                var token = PERSON.matcher(current);
                if (current.startsWith("{\"diaNascimento\":")) {
                    event(exchange, Map.of("role", "assistant", "content", "Data de nascimento "), null);
                    event(exchange, Map.of("content", "e telefone recebidos."), "stop");
                }
                else if (!token.find()) {
                    throw new IOException("Missing protected identity");
                }
                else if (current.contains("enviou o comprovante")) {
                    event(exchange, Map.of("role", "assistant", "content", "Qual dos dois "), null);
                    event(exchange, Map.of("content", "enviou o comprovante?"), "stop");
                }
                else {
                    String begin;
                    String end;
                    if (current.startsWith("Me llamo ")) {
                        begin = "Registro de ";
                        end = " recibido.";
                    }
                    else if (current.startsWith("Please contact ")) {
                        begin = "Contact request for ";
                        end = " received.";
                    }
                    else {
                        begin = followUp ? "A conta de " : "Cadastro de ";
                        end = followUp ? " está ativa." : " recebido.";
                    }
                    event(exchange, Map.of("role", "assistant", "content", begin), null);
                    event(exchange, Map.of("content", token.group().substring(0, 12)), null);
                    event(exchange, Map.of("content", token.group().substring(12)), null);
                    event(exchange, Map.of("content", end), "stop");
                }
            }
            exchange.getResponseBody().write("data: [DONE]\n\n".getBytes(UTF_8));
        }
    }

    private void event(HttpExchange exchange, Map<String, ?> delta, String reason) throws IOException {
        var choice = mapper.createObjectNode().put("index", 0).put("finish_reason", reason);
        choice.set("delta", mapper.valueToTree(delta));
        var event = Map.of("id", "local", "object", "chat.completion.chunk", "created", 1,
                "model", "simulation", "choices", List.of(choice));
        var stream = exchange.getResponseBody();
        stream.write(("data: " + mapper.writeValueAsString(event) + "\n\n").getBytes(UTF_8));
        stream.flush();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}

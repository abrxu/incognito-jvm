package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.function.FunctionToolCallback;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DedicatedChatModelTests {

    @ProtectedPrompt("Check {name}.")
    record Request(@Sensitive("PERSON") String name) {}

    private static Stream<ChatOptions> unsupportedDefaults() {
        return Stream.of(ChatOptions.builder().stopSequences(List.of("private")).build(),
                OpenAiChatOptions.builder().logitBias(Map.of("private", 1)).build(),
                OpenAiChatOptions.builder().serviceTier("private").build(),
                OpenAiChatOptions.builder().reasoningEffort("private").build(),
                OpenAiChatOptions.builder().verbosity("private").build(),
                OpenAiChatOptions.builder().user("private").build(),
                OpenAiChatOptions.builder().customHeaders(Map.of("trace", "private")).build(),
                OpenAiChatOptions.builder().metadata(Map.of("tenant", "private")).build(),
                OpenAiChatOptions.builder().extraBody(Map.of("messages", "private")).build(),
                OpenAiChatOptions.builder().promptCacheKey("private").build(),
                OpenAiChatOptions.builder().apiKey("private").build(),
                OpenAiChatOptions.builder().baseUrl("https://example.invalid").build(),
                OpenAiChatOptions.builder().organizationId("private").build(),
                OpenAiChatOptions.builder().store(true).build(),
                ToolCallingChatOptions.builder().toolCallbacks(
                        FunctionToolCallback.builder("extra", () -> "private").build()).build(),
                ToolCallingChatOptions.builder().toolContext("key", "private").build());
    }

    private static final class RecordingModel implements ChatModel {

        private final List<ChatOptions> received = new CopyOnWriteArrayList<>();
        private ChatOptions defaults = ChatOptions.builder().build();

        @Override
        public ChatOptions getOptions() {
            return defaults;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            received.add(prompt.getOptions());
            var call = new AssistantMessage.ToolCall("call_1", "function", "status", "{}");
            var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
            var end = ChatGenerationMetadata.builder().finishReason("tool_calls").build();
            return new ChatResponse(List.of(new Generation(message, end)));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }
    }

    private static Stream<ChatOptions> trustedDefaults() {
        return Stream.of(ChatOptions.builder().model("dedicated").temperature(0.2).maxTokens(37).build(),
                ToolCallingChatOptions.builder().model("dedicated").temperature(0.2).maxTokens(37).build(),
                OpenAiChatOptions.builder().model("dedicated").temperature(0.2).maxTokens(37).seed(42).build());
    }

    @ParameterizedTest
    @MethodSource("trustedDefaults")
    void resolvesDedicatedDefaultsForCallsAndStreams(ChatOptions defaults) {
        var model = new RecordingModel();
        model.defaults = defaults;
        var chat = new ProtectedChat(model);
        var request = new Request("Alice");
        try (var scope = new Scope()) {
            chat.call(scope, request);
            chat.stream(scope, request).blockLast(Duration.ofSeconds(5));
        }
        assertThat(model.received).hasSize(2).allSatisfy(options -> {
            assertThat(options.getModel()).isEqualTo("dedicated");
            assertThat(options.getTemperature()).isEqualTo(0.2);
            assertThat(options.getMaxTokens()).isEqualTo(37);
            if (defaults instanceof OpenAiChatOptions) {
                assertThat(options).isInstanceOfSatisfying(OpenAiChatOptions.class,
                        openAi -> assertThat(openAi.getSeed()).isEqualTo(42));
            }
        });
    }

    @ParameterizedTest
    @MethodSource("unsupportedDefaults")
    void preventsUnreviewedProviderFieldsInAllThreePaths(ChatOptions defaults) {
        var model = new RecordingModel();
        model.defaults = defaults;
        var request = new Request("Alice");
        try (var scope = new Scope()) {
            assertThatThrownBy(() -> new ProtectedChat(model).call(scope, request))
                    .hasMessage("Unsupported model defaults");
            assertThatThrownBy(() -> new ProtectedTools(model).stream(scope, request, "status", () -> request)
                    .blockLast(Duration.ofSeconds(5))).hasMessage("Unsupported model defaults");
            assertThatThrownBy(() -> IncognitoAdvisor.builder(model, Detector.baseline(), text -> true).build()
                    .prompt().user("private@example.org").call().content()).hasMessage("Unsupported model defaults");
            assertThat(model.received).isEmpty();
        }
    }

    @Test
    void checksAgainBeforeToolResultDispatch() {
        var model = new RecordingModel();
        var request = new Request("Alice");
        try (var scope = new Scope()) {
            assertThatThrownBy(() -> new ProtectedTools(model).call(scope, request, "status", () -> {
                model.defaults = OpenAiChatOptions.builder().user("private").build();
                return request;
            })).hasMessage("Unsupported model defaults");
            assertThat(model.received).hasSize(1);
        }
    }
}

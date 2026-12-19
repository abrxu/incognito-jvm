package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.Conversation;
import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.function.FunctionToolCallback;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdvisorToolTests {

    @ProtectedPrompt("Active. Contact {email}.")
    public record Active(@Sensitive("EMAIL") String email) {}

    private static final String SYSTEM = "Answer briefly.";
    private static final String EMAIL = "customer@example.org";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private final List<Prompt> outbound = new CopyOnWriteArrayList<>();
    private final AtomicInteger reads = new AtomicInteger();
    private String arguments = "{}";
    private String requestedName = "status";

    private ChatResponse respond(Prompt prompt) {
        outbound.add(prompt);
        if (outbound.size() == 1) {
            var call = new AssistantMessage.ToolCall("id_1", "function", requestedName, arguments);
            var request = AssistantMessage.builder().content("Ignored text").toolCalls(List.of(call)).build();
            var finish = ChatGenerationMetadata.builder().finishReason("tool_calls").build();
            return new ChatResponse(List.of(new Generation(request, finish)));
        }
        return new ChatResponse(List.of(new Generation(new AssistantMessage("Active"))));
    }

    private final ChatModel model = new ChatModel() {
        @Override
        public ChatOptions getOptions() {
            return ChatOptions.builder().model("dedicated").temperature(0.2).maxTokens(37).build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return respond(prompt);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(respond(prompt));
        }
    };

    private Active lookup() {
        reads.incrementAndGet();
        return new Active("internal@example.org");
    }

    private ChatClient.ChatClientRequestSpec approved() {
        return IncognitoAdvisor.builder(model, Detector.baseline(),
                text -> text.matches("<EMAIL:[a-f0-9]{32}>"), SYSTEM).build()
                .prompt().system(SYSTEM).user(EMAIL).advisors(IncognitoAdvisor.lookup("status", this::lookup));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void keepsTheSystemLiteralAndOnlyProtectedValuesAcrossBothTurns(boolean streaming) {
        var request = approved().options(ChatOptions.builder().model("ignored").temperature(0.9).maxTokens(100));
        String answer = streaming ? request.stream().content().blockLast(TIMEOUT) : request.call().content();
        assertThat(answer).isEqualTo("Active");
        assertThat(reads.get()).isOne();
        assertThat(outbound).hasSize(2);
        for (var prompt : outbound) {
            assertThat(prompt.getSystemMessage().getText()).isEqualTo(SYSTEM);
            assertThat(prompt.getUserMessage().getText()).matches("<EMAIL:[a-f0-9]{32}>");
            assertThat(prompt.getContents()).doesNotContain("example.org", "Ignored text");
            assertThat(prompt.getOptions().getModel()).isEqualTo("dedicated");
            assertThat(prompt.getOptions().getTemperature()).isEqualTo(0.2);
            assertThat(prompt.getOptions().getMaxTokens()).isEqualTo(37);
            assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolContext()).isNullOrEmpty();
        }
        var initial = outbound.getFirst();
        var followUp = outbound.getLast();
        assertThat(initial.getInstructions()).hasSize(2);
        assertThat(followUp.getInstructions()).hasSize(4);
        assertThat(followUp.getUserMessage().getText()).isEqualTo(initial.getUserMessage().getText());
        var options = (ToolCallingChatOptions) initial.getOptions();
        assertThat(options.getToolCallbacks()).singleElement().satisfies(callback ->
                assertThat(callback.getToolDefinition().name()).isEqualTo("status"));
        assertThat(((ToolCallingChatOptions) followUp.getOptions()).getToolCallbacks()).isNullOrEmpty();
        var result = (ToolResponseMessage) followUp.getInstructions().getLast();
        assertThat(result.getResponses()).singleElement().satisfies(response ->
                assertThat(response.responseData()).matches("Active[.] Contact <EMAIL:[a-f0-9]{32}>[.]"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectionAndReviewFailureCannotBeRetriedIntoALookup(boolean fail) {
        var client = IncognitoAdvisor.builder(model, Detector.baseline(), text -> {
            if (fail) {
                throw new IllegalArgumentException("Private policy detail");
            }
            return false;
        }).build();
        var response = client.prompt().user(EMAIL).advisors(IncognitoAdvisor.lookup("status", this::lookup)).call();
        assertThatThrownBy(response::content).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("Private policy detail");
        assertThatThrownBy(response::content).isInstanceOf(IllegalStateException.class);
        var stream = client.prompt().user(EMAIL).advisors(IncognitoAdvisor.lookup("status", this::lookup))
                .stream().content();
        assertThatThrownBy(() -> stream.retry(1).blockLast(TIMEOUT)).isInstanceOf(IllegalStateException.class);
        assertThat(reads.get()).isZero();
        assertThat(outbound).isEmpty();
    }

    @Test
    void disallowsExtraAdvisorParametersToolsAndChangedSystemTextBeforeDispatch() {
        var extra = FunctionToolCallback.builder("extra", () -> "private").build();
        assertThatThrownBy(() -> approved().tools(extra).call().content())
                .isInstanceOf(IllegalStateException.class).hasMessage("Unsupported media, tools or chat options");
        assertThatThrownBy(() -> approved().advisors(spec -> spec.param("extra", "private")).call().content())
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> approved().toolContext(java.util.Map.of("action", "restore")).stream().content().blockLast(TIMEOUT))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> approved().system("Changed").call().content())
                .isInstanceOf(RuntimeException.class);
        assertThat(reads.get()).isZero();
        assertThat(outbound).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void refusesModelSelectedIdentitiesAndUnknownTools(boolean wrongName) {
        if (wrongName) {
            requestedName = "restore";
        }
        else {
            arguments = "{\"subject\":\"other\"}";
        }
        assertThatThrownBy(() -> approved().stream().content().blockLast(TIMEOUT))
                .isInstanceOf(IllegalStateException.class);
        assertThat(reads.get()).isZero();
        assertThat(outbound).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closingDuringLookupBlocksTheFollowUp(boolean streaming) {
        try (var conversation = new Conversation()) {
            var client = IncognitoAdvisor.builder(model, Detector.baseline(),
                    text -> text.matches("<EMAIL:[a-f0-9]{32}>")).build();
            var request = client.prompt().user(EMAIL).advisors(IncognitoAdvisor.conversation(conversation))
                    .advisors(IncognitoAdvisor.lookup("status", () -> {
                        conversation.close();
                        return lookup();
                    }));
            assertThatThrownBy(() -> {
                if (streaming) {
                    request.stream().content().blockLast(TIMEOUT);
                }
                else {
                    request.call().content();
                }
            }).isInstanceOf(IllegalStateException.class);
            assertThat(reads).hasValue(1);
            assertThat(outbound).hasSize(1);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void introductoryTextDoesNotCountAsTheFinalAnswer(boolean emptyAnswer) {
        var streaming = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("Expected a stream");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                if (outbound.isEmpty()) {
                    var intro = new ChatResponse(List.of(new Generation(new AssistantMessage("Checking"))));
                    return Flux.just(intro, respond(prompt));
                }
                outbound.add(prompt);
                var answer = new AssistantMessage(emptyAnswer ? "" : "Active");
                var stop = ChatGenerationMetadata.builder().finishReason("stop").build();
                return Flux.just(new ChatResponse(List.of(new Generation(answer, stop))));
            }
        };
        try (var conversation = new Conversation()) {
            var client = IncognitoAdvisor.builder(streaming, Detector.baseline(),
                    text -> text.matches("<EMAIL:[a-f0-9]{32}>")).build();
            var result = client.prompt().user(EMAIL).advisors(IncognitoAdvisor.conversation(conversation))
                    .advisors(IncognitoAdvisor.lookup("status", this::lookup)).stream().content().collectList();
            if (emptyAnswer) {
                assertThatThrownBy(() -> result.block(TIMEOUT)).hasMessage("Incomplete conversation follow-up");
                assertThat(conversation.history()).isEmpty();
            }
            else {
                assertThat(result.block(TIMEOUT)).containsExactly("Checking", "Active");
                assertThat(conversation.history()).containsExactly(outbound.getFirst().getContents());
                assertThat(conversation.referencesFor("EMAIL", "internal@example.org")).isEmpty();
            }
            assertThat(outbound).hasSize(2);
            assertThat(reads).hasValue(1);
        }
    }
}

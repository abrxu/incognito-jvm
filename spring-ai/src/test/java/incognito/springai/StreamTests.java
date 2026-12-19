package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StreamTests {

    @ProtectedPrompt("{customer}")
    record Customer(@Sensitive("PERSON") String customer) {}

    private final List<Prompt> prompts = new ArrayList<>();

    private ProtectedChat chat(Function<Prompt, Flux<ChatResponse>> replies) {
        return new ProtectedChat(new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("Unexpected synchronous fallback");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                prompts.add(prompt);
                return replies.apply(prompt);
            }
        });
    }

    private ChatResponse chunk(String value) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(value))));
    }

    @Test
    void forwardsSplitTokensWithoutLookingUpOriginals() {
        try (var scope = new Scope()) {
            var stream = chat(prompt -> Flux.just(chunk(prompt.getContents().substring(0, 3)),
                    chunk(prompt.getContents().substring(3)))).stream(scope, new Customer("João"));
            assertThat(prompts).isEmpty();
            var text = stream.map(response -> response.getResult().getOutput().getText())
                    .reduce("", String::concat).block();
            assertThat(prompts).hasSize(1);
            var prompt = prompts.getFirst();
            assertThat(text).isEqualTo(prompt.getContents()).matches("<PERSON:[0-9a-f]{32}>");
            assertThat(((ToolCallingChatOptions) prompt.getOptions()).getInternalToolExecutionEnabled()).isFalse();
        }
    }

    @Test
    void cancelsTheProviderWhenTheSubscriberStops() {
        var cancelled = new AtomicBoolean();
        try (var scope = new Scope()) {
            var model = chat(prompt -> Flux.just(chunk("first"), chunk("second"))
                    .doOnCancel(() -> cancelled.set(true)));
            model.stream(scope, new Customer("João")).take(1).blockLast();
            assertThat(cancelled).isTrue();
            assertThat(prompts).hasSize(1);
        }
    }

    @Test
    void rejectsInvalidInputAndClosedScopesBeforeDispatch() {
        var model = chat(prompt -> Flux.empty());
        Flux<ChatResponse> deferred;
        try (var scope = new Scope()) {
            assertThatThrownBy(() -> model.stream(scope, new Customer(" ")).blockLast())
                    .isInstanceOf(IllegalArgumentException.class);
            deferred = model.stream(scope, new Customer("João"));
        }
        assertThatThrownBy(deferred::blockLast).isInstanceOf(IllegalStateException.class);
        assertThat(prompts).isEmpty();
    }

    @Test
    void propagatesMidStreamErrorsWithoutRetrying() {
        try (var scope = new Scope()) {
            var failure = new IllegalStateException("Interrupted");
            var model = chat(prompt -> Flux.just(chunk("first")).concatWith(Flux.error(failure)));
            assertThatThrownBy(() -> model.stream(scope, new Customer("João")).blockLast()).isSameAs(failure);
            assertThat(prompts).hasSize(1);
        }
    }
}

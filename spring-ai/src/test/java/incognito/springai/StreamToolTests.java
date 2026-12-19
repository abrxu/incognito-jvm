package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.StreamingParts;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StreamToolTests {

    @ProtectedPrompt("Check {person}.")
    record Request(@Sensitive("PERSON") String person) {}

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private final AtomicInteger invocations = new AtomicInteger();
    private final AtomicInteger reads = new AtomicInteger();

    private ProtectedTools model(IntFunction<Flux<ChatResponse>> response) {
        return new ProtectedTools(new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("Unexpected synchronous fallback");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return response.apply(invocations.incrementAndGet());
            }
        });
    }

    private Flux<ChatResponse> stream(Scope scope, ProtectedTools tools) {
        return tools.stream(scope, new Request("Alice"), "status", () -> {
            reads.incrementAndGet();
            return new Request("Bob");
        });
    }

    private ChatResponse call(String name, String arguments, String finish) {
        var call = new AssistantMessage.ToolCall("id_1", "function", name, arguments);
        var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
        var metadata = ChatGenerationMetadata.builder().finishReason(finish).build();
        return new ChatResponse(List.of(new Generation(message, metadata)));
    }

    private ChatResponse lookup() {
        return call("status", "{}", "TOOL_CALLS");
    }

    private ChatResponse fragment(boolean mixed) {
        var call = new AssistantMessage.ToolCall("id_1", "function", "status", "{");
        var part = StreamingParts.partial(ToolCallPart.of(call), 0);
        var output = AssistantMessage.builder().parts(mixed ? List.of(part, TextPart.of("ignored")) : List.of(part)).build();
        return new ChatResponse(List.of(new Generation(output)));
    }

    @Test
    void incompleteOrMixedArgumentsDoNotReachTheCallerOrStartARead() {
        try (var scope = new Scope()) {
            for (var replies : List.of(Flux.just(fragment(false)), Flux.just(fragment(true)),
                    Flux.just(fragment(false), call("status", "{\"private\":1}", "tool_calls")))) {
                assertThatThrownBy(() -> stream(scope, model(index -> replies)).doOnNext(chunk -> {
                    throw new AssertionError("Unexpected tool fragment");
                }).blockLast(TIMEOUT)).isInstanceOf(IllegalStateException.class);
            }
            assertThat(reads.get()).isZero();
        }
    }

    @Test
    void secondTurnToolFragmentsAreSuppressedBeforeTheBudgetRejection() {
        try (var scope = new Scope()) {
            var sequence = model(index -> Flux.just(fragment(false), lookup()));
            assertThatThrownBy(() -> stream(scope, sequence).doOnNext(chunk -> {
                throw new AssertionError("Unexpected tool fragment");
            }).blockLast(TIMEOUT)).hasMessage("Tool budget exhausted");
            assertThat(invocations.get()).isEqualTo(2);
            assertThat(reads.get()).isOne();
        }
    }

    @Test
    void rejectsExtraToolCallsAndDoesNotEmitTheirFrames() {
        try (var scope = new Scope()) {
            var stream = stream(scope, model(index -> Flux.just(lookup())));
            assertThat(invocations.get()).isZero();
            assertThatThrownBy(() -> stream.doOnNext(chunk -> {
                throw new AssertionError("Unexpected tool frame");
            }).blockLast(TIMEOUT)).hasMessage("Tool budget exhausted");
            assertThat(invocations.get()).isEqualTo(2);
            assertThat(reads.get()).isOne();
        }
    }

    @Test
    void rejectsUnknownToolsArgumentsTruncationAndRepeatedCalls() {
        try (var scope = new Scope()) {
            for (var replies : List.of(Flux.just(call("restore", "{}", "tool_calls")),
                    Flux.just(call("status", "{\"document\":1}", "tool_calls")),
                    Flux.just(call("status", "{}", "length")), Flux.just(lookup(), lookup()))) {
                var stream = stream(scope, model(index -> replies));
                assertThatThrownBy(() -> stream.blockLast(TIMEOUT)).isInstanceOf(IllegalStateException.class);
            }
            assertThat(reads.get()).isZero();
            assertThat(invocations.get()).isEqualTo(4);
        }
    }

    @Test
    void waitsForSuccessfulCompletionBeforeReading() {
        try (var scope = new Scope()) {
            var failure = new IllegalStateException("Interrupted");
            var stream = stream(scope, model(index -> Flux.just(lookup()).concatWith(Flux.error(failure))));
            assertThatThrownBy(() -> stream.blockLast(TIMEOUT)).isSameAs(failure);
            assertThat(invocations.get()).isOne();
            assertThat(reads.get()).isZero();
        }
    }

    @Test
    void closesPendingToolStreamOnCancellationWithoutReading() {
        try (var scope = new Scope()) {
            var cancelled = new AtomicBoolean();
            var tools = model(index -> Flux.just(lookup()).concatWith(Flux.never())
                    .doOnCancel(() -> cancelled.set(true)));
            var subscription = stream(scope, tools).subscribe();
            subscription.dispose();
            assertThat(cancelled).isTrue();
            assertThat(invocations.get()).isOne();
            assertThat(reads.get()).isZero();
        }
    }

    @Test
    void suppressesPrivateLookupErrors() {
        try (var scope = new Scope()) {
            var tools = model(index -> Flux.just(lookup()));
            var stream = tools.stream(scope, new Request("Alice"), "status", () -> {
                throw new IllegalArgumentException("Sensitive detail");
            });
            assertThatThrownBy(() -> stream.blockLast(TIMEOUT))
                    .hasMessage("Local lookup or protection failed").hasNoCause();
            assertThat(invocations.get()).isOne();
        }
    }

    @Test
    void emitsOrdinaryTextImmediatelyWithoutAnyLookup() {
        try (var scope = new Scope()) {
            var answer = new ChatResponse(List.of(new Generation(new AssistantMessage("Ready"))));
            var tools = model(index -> Flux.just(answer).concatWith(Flux.never()));
            assertThat(stream(scope, tools).take(1).blockLast(TIMEOUT)).isSameAs(answer);
            assertThat(invocations.get()).isOne();
            assertThat(reads.get()).isZero();
        }
    }

    @Test
    void rejectsToolRequestsAfterTextTermination() {
        try (var scope = new Scope()) {
            for (var reason : List.of("STOP", "length")) {
                var finish = ChatGenerationMetadata.builder().finishReason(reason).build();
                var end = new ChatResponse(List.of(new Generation(new AssistantMessage("done"), finish)));
                var tools = model(index -> Flux.just(end, lookup()));
                assertThatThrownBy(() -> stream(scope, tools).blockLast(TIMEOUT))
                        .hasMessage("Unexpected generation after completed turn");
            }
            assertThat(reads).hasValue(0);
            assertThat(invocations).hasValue(2);
        }
    }

    @Test
    void permitsIntroductoryTextAndReturnsTheActualFollowUp() {
        try (var scope = new Scope()) {
            var partial = new ChatResponse(List.of(new Generation(new AssistantMessage("partial"))));
            var answer = new ChatResponse(List.of(new Generation(new AssistantMessage("finished"))));
            var tools = model(index -> index == 1 ? Flux.just(partial, lookup()) : Flux.just(answer));
            assertThat(stream(scope, tools).collectList().block(TIMEOUT)).containsExactly(partial, answer);
            assertThat(reads).hasValue(1);
            assertThat(invocations).hasValue(2);
        }
    }

    @Test
    void skipsLookupWhenScopeClosedDuringFirstLeg() {
        try (var scope = new Scope()) {
            var tools = model(index -> Flux.just(lookup()).doOnComplete(scope::close));
            assertThatThrownBy(() -> stream(scope, tools).blockLast(TIMEOUT)).hasMessage("Scope closed");
            assertThat(reads).hasValue(0);
            assertThat(invocations).hasValue(1);
        }
    }
}

package incognito.boot;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import incognito.Conversation;
import incognito.Detector;
import incognito.Scope;
import incognito.onnx.PtBrDetector;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import incognito.springai.ProtectedChat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewedStreamingTests {

    private static final String MESSAGE = "João Silva e Maria Souza entraram na sala.";
    private static final String REVIEWED = "<PERSON:[0-9a-f]{32}> e <PERSON:[0-9a-f]{32}> entraram na sala[.]";

    @EnableAutoConfiguration
    static class Consumer {}

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void concurrentCallsAndStreamsShareTheModelButKeepSeparateReferences() {
        var called = new AtomicReference<String>();
        var streamed = new AtomicReference<String>();
        var model = new ChatModel() {
            private ChatResponse accept(Prompt prompt, AtomicReference<String> received) {
                assertThat(prompt.getInstructions()).hasSize(1);
                var text = prompt.getInstructions().getFirst().getText();
                assertThat(text).doesNotContain("João", "Silva", "Maria", "Souza");
                assertThat(received.compareAndSet(null, text)).isTrue();
                var stop = ChatGenerationMetadata.builder().finishReason("STOP").build();
                return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"), stop)));
            }

            @Override
            public ChatResponse call(Prompt prompt) {
                return accept(prompt, called);
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.just(accept(prompt, streamed));
            }
        };
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withBean(ChatModel.class, () -> model)
                .withBean(DispatchReview.class, () -> text -> text.matches(REVIEWED))
                .withPropertyValues("spring.incognito.advisor.enabled=true", "spring.incognito.onnx.enabled=true",
                        "spring.incognito.onnx.max-concurrent-inferences=2",
                        "spring.incognito.onnx.directory=" + System.getProperty("incognito.ptbr.directory"))
                .run(context -> {
                    assertThat(context).hasSingleBean(PtBrDetector.class);
                    var client = context.getBean(ChatClient.Builder.class).build();
                    var start = new CyclicBarrier(2);
                    try (var first = new Conversation(); var second = new Conversation();
                            var pool = Executors.newFixedThreadPool(2)) {
                        var call = pool.submit(() -> {
                            start.await(10, TimeUnit.SECONDS);
                            return client.prompt().user(MESSAGE).advisors(IncognitoAdvisor.conversation(first))
                                    .call().content();
                        });
                        var stream = pool.submit(() -> {
                            start.await(10, TimeUnit.SECONDS);
                            return client.prompt().user(MESSAGE).advisors(IncognitoAdvisor.conversation(second))
                                    .stream().content().blockLast(Duration.ofSeconds(10));
                        });
                        assertThat(call.get(15, TimeUnit.SECONDS)).isEqualTo("ok");
                        assertThat(stream.get(15, TimeUnit.SECONDS)).isEqualTo("ok");
                        assertThat(first.history()).containsExactly(called.get());
                        assertThat(second.history()).containsExactly(streamed.get());
                        for (var name : List.of("João Silva", "Maria Souza")) {
                            var tokens = first.referencesFor("PERSON", name);
                            assertThat(tokens).hasSize(1);
                            assertThat(second.referencesFor("PERSON", name)).hasSize(1).doesNotContainAnyElementsOf(tokens);
                        }
                    }
                });
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void bootDiscoversDetectorAndSendsOnlyReviewedTokensToStream() {
        var calls = new AtomicInteger();
        var model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("No synchronous fallback");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                calls.incrementAndGet();
                assertThat(prompt.getContents()).doesNotContain("João", "Silva", "Maria", "Souza");
                return Flux.just(new ChatResponse(List.of()));
            }
        };
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withBean(ChatModel.class, () -> model)
                .withPropertyValues("spring.incognito.onnx.enabled=true",
                        "spring.incognito.onnx.directory=" + System.getProperty("incognito.ptbr.directory"))
                .run(context -> {
                    try (var scope = new Scope()) {
                        var detector = context.getBean(Detector.class);
                        var chat = context.getBean(ProtectedChat.class);
                        var stream = chat.streamReviewed(scope, MESSAGE, detector, text -> text.matches(REVIEWED));
                        assertThat(calls.get()).isZero();
                        assertThat(stream.blockLast()).isNotNull();
                        assertThat(calls.get()).isOne();
                    }
                });
    }
}

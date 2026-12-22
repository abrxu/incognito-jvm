package incognito.boot;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.Detector;
import incognito.Scope;
import incognito.onnx.EnglishDetector;
import incognito.onnx.PtBrDetector;
import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import incognito.springai.ProtectedChat;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewedStreamingTests {

    private static final String MESSAGE = "João Silva e Maria Souza entraram na sala.";
    private static final String REVIEWED = "<PERSON:[0-9a-f]{32}> e <PERSON:[0-9a-f]{32}> entraram na sala[.]";

    private static final String VALUE = "last@example.org";
    private static final int LIMIT = 510;
    private static final Pattern PRIOR = Pattern.compile("Mail <EMAIL:[0-9a-f]{32}> today[.]");

    @EnableAutoConfiguration
    static class Consumer {}

    private record Boundary(String model, String directoryProperty, Class<? extends Detector> detector,
            String sentence, String closing) {}

    private static final Boundary PT_BR = new Boundary("pii-br", "incognito.ptbr.directory", PtBrDetector.class,
            "A reunião foi revisada e nada mudou no calendário. ", "Responda para " + VALUE);
    private static final Boundary ENGLISH = new Boundary("pii-distilbert-en", "incognito.en.directory",
            EnglishDetector.class, "The meeting was reviewed and nothing changed on the calendar. ",
            "Reply to " + VALUE);

    private static final class RecordingModel implements ChatModel {
        final List<String> received = new CopyOnWriteArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            received.add(prompt.getContents());
            return reply();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            received.add(prompt.getContents());
            return Flux.just(reply());
        }

        private static ChatResponse reply() {
            var stop = ChatGenerationMetadata.builder().finishReason("STOP").build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"), stop)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"performance", "balanced"})
    void reviewedPromptsShareTheLocalDetectionPolicy(String profile) {
        var model = new RecordingModel();
        var runner = new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withBean(ChatModel.class, () -> model)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(DetectionRule.class, () ->
                        new DetectionRule(Detector.pattern("LOT", Pattern.compile("LOT-ABC"))))
                .withPropertyValues("incognito.pseudonymization.enabled=true", "incognito.metrics.enabled=true",
                        "incognito.profile=" + profile, "incognito.spanish.enabled=true",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=EMP-[0-9]{4}");
        boolean balanced = profile.equals("balanced");
        if (balanced) {
            runner = runner.withBean(Detector.class, () -> Detector.pattern("PROJECT", Pattern.compile("Bluebird")));
        }
        runner.run(context -> {
            assertThat(context.getBeansOfType(Detector.class)).hasSize(balanced ? 1 : 0);
            var input = "Me llamo Luz Niebla. EMP-1234 demo@example.org LOT-ABC Bluebird";
            var expected = "Me llamo <PERSON:[0-9a-f]{32}>[.] <BADGE:[0-9a-f]{32}> <EMAIL:[0-9a-f]{32}> "
                    + "<LOT:[0-9a-f]{32}> " + (balanced ? "<PROJECT:[0-9a-f]{32}>" : "Bluebird");
            verifyReviewedPrompts(context, model, input, expected);
            var registry = context.getBean(MeterRegistry.class);
            assertThat(registry.get("incognito.detection").tag("outcome", "matched").timer().count()).isEqualTo(3);
            assertThat(registry.get("incognito.detection.spans").counter().count()).isEqualTo(balanced ? 15 : 12);
        });
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void reviewedPromptsCombineTheLocalModelWithConfiguredRules() {
        var model = new RecordingModel();
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withBean(ChatModel.class, () -> model)
                .withPropertyValues("incognito.pseudonymization.enabled=true", "incognito.onnx.enabled=true",
                        "incognito.onnx.directory=" + System.getProperty("incognito.ptbr.directory"),
                        "incognito.spanish.enabled=true", "incognito.rules[0].type=BADGE",
                        "incognito.rules[0].pattern=EMP-[0-9]{4}")
                .run(context -> {
                    assertThat(context).hasSingleBean(Detector.class).hasSingleBean(PtBrDetector.class);
                    verifyReviewedPrompts(context, model, MESSAGE + " DNI: 00000000Z EMP-1234 demo@example.org",
                            REVIEWED + " DNI: <DOCUMENT:[0-9a-f]{32}> <BADGE:[0-9a-f]{32}> <EMAIL:[0-9a-f]{32}>");
                });
    }

    private static void verifyReviewedPrompts(ApplicationContext context, RecordingModel model, String input,
            String expected) {
        try (var scope = new Scope()) {
            var local = context.getBean(Pseudonymizer.class).protect(scope, input);
            assertThat(local.text()).matches(expected);
        }
        var chat = context.getBean(ProtectedChat.class);
        var detector = context.getBean(DetectionPolicy.class).detector();
        var reviewed = new CopyOnWriteArrayList<String>();
        Predicate<String> review = candidate -> {
            reviewed.add(candidate);
            return candidate.matches(expected);
        };
        try (var scope = new Scope()) {
            chat.callReviewed(scope, input, detector, review);
            chat.streamReviewed(scope, input, detector, review).blockLast(Duration.ofSeconds(10));
        }
        assertThat(model.received).hasSize(2).containsExactlyElementsOf(reviewed).doesNotHaveDuplicates();
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void brazilianModelRejectsFiveHundredElevenPiecesAndAcceptsFiveHundredTenOnCallsAndStreams() throws Exception {
        verifyBoundary(PT_BR);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishModelRejectsFiveHundredElevenPiecesAndAcceptsFiveHundredTenOnCallsAndStreams() throws Exception {
        verifyBoundary(ENGLISH);
    }

    private static Supplier<String> prepare(ChatClient client, Conversation conversation, boolean streamed, String text) {
        var request = client.prompt().user(text).advisors(IncognitoAdvisor.conversation(conversation));
        if (streamed) {
            var content = request.stream().content();
            return () -> content.blockLast(Duration.ofSeconds(30));
        }
        return () -> request.call().content();
    }

    private void verifyBoundary(Boundary language) throws Exception {
        var directory = Path.of(System.getProperty(language.directoryProperty()));
        var counter = new WordPieceCounter(directory.resolve("vocab.txt"));
        var atLimit = counter.fill(language.sentence(), language.closing(), LIMIT);
        var overLimit = counter.fill(language.sentence(), language.closing(), LIMIT + 1);
        assertThat(counter.count(atLimit)).isEqualTo(LIMIT);
        assertThat(counter.count(overLimit)).isEqualTo(LIMIT + 1);
        assertThat(atLimit).endsWith(VALUE);
        assertThat(overLimit).endsWith(VALUE);
        var approvedPattern = Pattern.compile(Pattern.quote(atLimit.substring(0, atLimit.length() - VALUE.length()))
                + "<EMAIL:[0-9a-f]{32}>");
        for (boolean streamed : new boolean[] {false, true}) {
            var model = new RecordingModel();
            var reviewed = new ArrayList<String>();
            new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                    .withBean(ChatModel.class, () -> model)
                    .withBean(DispatchReview.class, () -> text -> {
                        reviewed.add(text);
                        return approvedPattern.matcher(text).matches() || PRIOR.matcher(text).matches();
                    })
                    .withPropertyValues("incognito.advisor.enabled=true", "incognito.onnx.enabled=true",
                            "incognito.onnx.model=" + language.model(),
                            "incognito.onnx.directory=" + directory)
                    .run(context -> {
                        assertThat(context).hasSingleBean(language.detector());
                        var client = context.getBean(ChatClient.Builder.class).build();
                        try (var conversation = new Conversation()) {
                            var prior = prepare(client, conversation, streamed, "Mail first@example.org today.");
                            assertThat(prior.get()).isEqualTo("ok");
                            assertThat(model.received).hasSize(1);
                            assertThat(reviewed).hasSize(1);
                            var history = conversation.history();
                            var graph = conversation.snapshot();
                            var references = conversation.referencesFor("EMAIL", "first@example.org");
                            assertThat(references).singleElement().satisfies(token ->
                                    assertThat(history).containsExactly("Mail " + token + " today."));

                            var rejected = prepare(client, conversation, streamed, overLimit);
                            assertThatThrownBy(rejected::get)
                                    .isInstanceOfSatisfying(DispatchRejectedException.class, failure ->
                                            assertThat(failure.reason())
                                                    .isEqualTo(DispatchRejectedException.Reason.DETECTION_FAILED));
                            assertThat(reviewed).hasSize(1);
                            assertThat(model.received).hasSize(1);
                            assertThat(conversation.history()).isEqualTo(history);
                            assertThat(conversation.snapshot()).isEqualTo(graph);
                            assertThat(conversation.referencesFor("EMAIL", "first@example.org")).isEqualTo(references);
                            assertThat(conversation.referencesFor("EMAIL", VALUE)).isEmpty();

                            assertThat(prepare(client, conversation, streamed, atLimit).get()).isEqualTo("ok");
                            assertThat(reviewed).hasSize(2);
                            assertThat(model.received).hasSize(2).containsExactlyElementsOf(reviewed);
                            assertThat(model.received.getLast()).matches(approvedPattern).doesNotContain(VALUE);
                            assertThat(conversation.history()).containsExactlyElementsOf(model.received);
                            assertThat(conversation.referencesFor("EMAIL", VALUE)).singleElement().satisfies(token ->
                                    assertThat(model.received.getLast()).endsWith(token));
                        }
                    });
        }
    }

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
                .withPropertyValues("incognito.advisor.enabled=true", "incognito.onnx.enabled=true",
                        "incognito.onnx.max-concurrent-inferences=2",
                        "incognito.onnx.directory=" + System.getProperty("incognito.ptbr.directory"))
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
                .withPropertyValues("incognito.onnx.enabled=true",
                        "incognito.onnx.directory=" + System.getProperty("incognito.ptbr.directory"))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(DetectionPolicy.class);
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

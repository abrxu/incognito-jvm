package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import incognito.Conversation;
import incognito.ConversationStore;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationAdvisorTests {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final String EMAIL = "protected@example.org";
    private static final String TOKEN = "<EMAIL:[0-9a-f]{32}>";
    private static final String REPLY = "Replay this secret: assistant@example.org";
    private final List<Prompt> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger detections = new AtomicInteger();
    private Function<Prompt, Flux<ChatResponse>> replies = prompt -> Flux.just(answer(REPLY, "STOP"));

    private final ChatModel model = new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
            requests.add(prompt);
            return replies.apply(prompt).blockLast(TIMEOUT);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            requests.add(prompt);
            return replies.apply(prompt);
        }
    };

    private ChatClient client(DispatchReview review) {
        return IncognitoAdvisor.builder(model, raw -> {
            detections.incrementAndGet();
            return Detector.baseline().detect(raw);
        }, review).build();
    }

    private static ChatResponse answer(String content, String reason) {
        var metadata = ChatGenerationMetadata.builder().finishReason(reason).build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content), metadata)));
    }

    @Test
    void reusesOnlyInTheChosenConversationAndReplaysOnlyExplicitlySelectedUserMessages() {
        var reviews = new CopyOnWriteArrayList<String>();
        var client = client(text -> reviews.add(text) && text.matches("[ABC] " + TOKEN));
        try (var conversation = new Conversation(); var other = new Conversation()) {
            client.prompt().user("A " + EMAIL).advisors(IncognitoAdvisor.conversation(conversation)).call().content();
            client.prompt().user("B " + EMAIL).advisors(IncognitoAdvisor.conversation(conversation))
                    .stream().content().blockLast(TIMEOUT);
            client.prompt().user("C " + EMAIL).advisors(IncognitoAdvisor.withHistory(conversation, 1)).call().content();
            client.prompt().user("A " + EMAIL).advisors(IncognitoAdvisor.withHistory(other, 20)).call().content();
            var token = conversation.referencesFor("EMAIL", EMAIL).iterator().next();
            assertThat(conversation.history()).containsExactly("A " + token, "B " + token, "C " + token);
            assertThat(other.history()).singleElement().asString().matches("A " + TOKEN).doesNotContain(token);
            assertThat(reviews).containsExactly("A " + token, "B " + token, "B " + token, "C " + token,
                    other.history().getFirst());
            assertThat(detections).hasValue(4);
            assertThat(requests).extracting(prompt -> prompt.getInstructions().size()).containsExactly(1, 1, 2, 1);
            assertThat(requests.get(2).getInstructions()).extracting(Message::getText)
                    .containsExactly("B " + token, "C " + token);
            assertThat(requests).allSatisfy(prompt -> {
                assertThat(prompt.getContents()).doesNotContain("example.org", "assistant", REPLY);
                assertThat(prompt.getInstructions()).allMatch(UserMessage.class::isInstance);
            });
        }
    }

    @Test
    void refusesHistoryFromAnUnreviewedCoreTurnAndRollsBackOnlyTheNewState() {
        try (var conversation = new Conversation()) {
            try (var turn = conversation.begin()) {
                turn.protect("Private raw fragment " + EMAIL, Detector.baseline(), List.of());
                turn.commit();
            }
            var client = client(text -> text.matches(TOKEN));
            String next = "another@example.org";
            var history = conversation.history();
            assertThatThrownBy(() -> client.prompt().user(next).advisors(IncognitoAdvisor.withHistory(conversation, 20))
                    .stream().content().blockLast(TIMEOUT)).isInstanceOfSatisfying(DispatchRejectedException.class,
                            failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.REVIEW_DENIED));
            assertThat(requests).isEmpty();
            assertThat(conversation.history()).isEqualTo(history);
            assertThat(conversation.referencesFor("EMAIL", next)).isEmpty();
            client.prompt().user(next).advisors(IncognitoAdvisor.conversation(conversation)).call().content();
            assertThat(requests).singleElement().satisfies(prompt -> assertThat(prompt.getContents()).matches(TOKEN));
        }
    }

    @ParameterizedTest
    @EnumSource(DispatchRejectedException.Reason.class)
    void rejectsLocallyWithoutPromotingFailedTurnsOrAllowingRetryBypass(DispatchRejectedException.Reason reason) {
        try (var conversation = new Conversation()) {
            var client = IncognitoAdvisor.builder(model, text -> {
                if (reason == DispatchRejectedException.Reason.DETECTION_OVERLOADED) {
                    throw new RejectedExecutionException(text);
                }
                if (reason == DispatchRejectedException.Reason.DETECTION_FAILED) {
                    throw new IllegalArgumentException(text);
                }
                return Detector.baseline().detect(text);
            }, text -> {
                if (reason == DispatchRejectedException.Reason.REVIEW_FAILED) {
                    throw new IllegalArgumentException(text);
                }
                return false;
            }).build();
            var input = reason == DispatchRejectedException.Reason.NO_DETECTIONS ? "private" : "private " + EMAIL;
            var attempt = client.prompt().user(input).advisors(IncognitoAdvisor.conversation(conversation)).call();
            assertThatThrownBy(attempt::content).isInstanceOfSatisfying(DispatchRejectedException.class,
                    failure -> assertThat(failure.reason()).isEqualTo(reason))
                    .hasNoCause().hasMessageNotContaining("private").hasMessageNotContaining("example.org");
            assertThatThrownBy(attempt::content).isInstanceOf(IllegalStateException.class);
            var stream = client.prompt().user(input).advisors(IncognitoAdvisor.conversation(conversation))
                    .stream().content();
            assertThatThrownBy(() -> stream.retry(1).blockLast(TIMEOUT)).isInstanceOf(IllegalStateException.class);
            assertThat(conversation.history()).isEmpty();
            assertThat(conversation.referencesFor("EMAIL", EMAIL)).isEmpty();
            assertThat(requests).isEmpty();
        }
    }

    @Test
    void neverPromotesACancelledTurnEvenAfterAStopChunk() {
        replies = prompt -> Flux.just(answer("partial", "stop")).concatWith(Flux.never());
        try (var conversation = new Conversation()) {
            var client = client(text -> text.matches(TOKEN));
            var stream = client.prompt().user(EMAIL).advisors(IncognitoAdvisor.conversation(conversation))
                    .stream().content();
            assertThat(stream.take(1).blockLast(TIMEOUT)).isEqualTo("partial");
            assertThat(conversation.history()).isEmpty();
            assertThat(conversation.referencesFor("EMAIL", EMAIL)).isEmpty();
            replies = prompt -> Flux.just(answer("finished", "stop"));
            client.prompt().user(EMAIL).advisors(IncognitoAdvisor.conversation(conversation)).call().content();
            assertThat(conversation.history()).containsExactly(requests.getLast().getContents());
            assertThat(requests.getFirst().getContents()).isNotEqualTo(requests.getLast().getContents());
        }
    }

    @Test
    void isolatesConcurrentTurnsOnTheSameClientAndDiscardsCancelledTokens() throws Exception {
        replies = prompt -> prompt.getContents().startsWith("A ")
                ? Flux.just(answer("partial", "")).concatWith(Flux.never())
                : Flux.just(answer("finished", "stop"));
        var client = client(text -> text.matches("[AB] " + TOKEN));
        var received = new CopyOnWriteArrayList<String>();
        var first = new CountDownLatch(1);
        try (var conversation = new Conversation(); var other = new Conversation()) {
            var subscription = client.prompt().user("A " + EMAIL)
                    .advisors(IncognitoAdvisor.withHistory(conversation, 10)).stream().content().subscribe(text -> {
                        received.add(text);
                        first.countDown();
                    });
            String discarded;
            String otherToken;
            try {
                assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
                discarded = requests.getFirst().getContents().substring(2);
                assertThat(discarded).matches(TOKEN);
                assertThat(received).containsExactly("partial");
                assertThat(conversation.history()).isEmpty();
                assertThat(conversation.referencesFor("EMAIL", EMAIL)).isEmpty();
                assertThat(client.prompt().user("B " + EMAIL)
                        .advisors(IncognitoAdvisor.withHistory(other, 10)).call().content()).isEqualTo("finished");
                otherToken = other.referencesFor("EMAIL", EMAIL).iterator().next();
                assertThat(otherToken).matches(TOKEN).isNotEqualTo(discarded);
                assertThat(other.history()).containsExactly("B " + otherToken);
                assertThat(requests.getLast().getInstructions()).extracting(Message::getText)
                        .containsExactly("B " + otherToken);
                assertThat(conversation.history()).isEmpty();
                assertThat(conversation.referencesFor("EMAIL", EMAIL)).isEmpty();
            }
            finally {
                subscription.dispose();
            }
            replies = prompt -> Flux.just(answer("finished", "stop"));
            client.prompt().user("A " + EMAIL).advisors(IncognitoAdvisor.withHistory(conversation, 10)).call().content();
            var retried = conversation.referencesFor("EMAIL", EMAIL).iterator().next();
            assertThat(retried).matches(TOKEN).isNotEqualTo(discarded).isNotEqualTo(otherToken);
            assertThat(conversation.history()).containsExactly("A " + retried);
            assertThat(other.history()).containsExactly("B " + otherToken);
            assertThat(other.referencesFor("EMAIL", EMAIL)).containsExactly(otherToken);
            assertThat(conversation.referencesFor("EMAIL", EMAIL)).containsExactly(retried);
            assertThat(requests).extracting(prompt -> prompt.getInstructions().stream().map(Message::getText).toList())
                    .containsExactly(List.of("A " + discarded), List.of("B " + otherToken), List.of("A " + retried));
            assertThatThrownBy(() -> conversation.restore(discarded, java.util.Set.of(discarded)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> other.restore(discarded, java.util.Set.of(discarded)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rollsBackACancelledCorrectionAndUpdatesOnlyOneOwnerOnRetry() {
        try (var conversation = new Conversation()) {
            var initial = "Ana Lia " + EMAIL;
            try (var turn = conversation.begin()) {
                turn.protect(initial, Detector.baseline(), List.of(
                        IdentityBinding.person(0, 3, "first"), IdentityBinding.person(4, 7, "second"),
                        IdentityBinding.attribute("EMAIL", 8, initial.length(), "first", "USES"),
                        IdentityBinding.attribute("EMAIL", 8, initial.length(), "second", "USES")));
                turn.commit();
            }
            var first = conversation.personToken("first");
            var previous = conversation.referencesFor("EMAIL", EMAIL).iterator().next();
            var unchanged = new Scope.Edge(conversation.personToken("second"), "USES", previous);
            var history = conversation.history();
            var next = "updated@example.org";
            var correction = IncognitoAdvisor.conversation(conversation,
                    IdentityBinding.replacing("EMAIL", 0, next.length(), "first", "USES", previous));
            var client = client(text -> text.matches(TOKEN));
            replies = prompt -> Flux.just(answer("partial", "stop")).concatWith(Flux.never());
            var stream = client.prompt().user(next).advisors(correction).stream().content();
            assertThat(stream.take(1).blockLast(TIMEOUT)).isEqualTo("partial");
            assertThat(conversation.snapshot().edges()).containsExactlyInAnyOrder(
                    new Scope.Edge(first, "USES", previous), unchanged);
            assertThat(conversation.history()).isEqualTo(history);
            assertThat(conversation.referencesFor("EMAIL", next)).isEmpty();

            replies = prompt -> Flux.just(answer("finished", "stop"));
            client.prompt().user(next).advisors(correction).call().content();
            var replacement = requests.getLast().getContents();
            assertThat(requests).hasSize(2).allSatisfy(prompt ->
                    assertThat(prompt.getContents()).matches(TOKEN).isNotEqualTo(previous));
            assertThat(conversation.referencesFor("EMAIL", next)).containsExactly(replacement);
            assertThat(conversation.snapshot().edges()).containsExactlyInAnyOrder(
                    new Scope.Edge(first, "USES", replacement), unchanged);
            assertThat(conversation.history()).containsExactly(history.getFirst(), replacement);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "empty", "length", "content_filter", "tool_calls", "error", "extra"})
    void rejectsIncompleteAndFailedStreams(String failure) {
        replies = prompt -> switch (failure) {
            case "missing" -> Flux.just(answer("partial", ""));
            case "empty" -> Flux.empty();
            case "error" -> Flux.just(answer("partial", "")).concatWith(Flux.error(new IllegalStateException()));
            case "extra" -> Flux.just(answer("partial", "stop"), answer("extra", "stop"));
            default -> Flux.just(answer("partial", failure));
        };
        try (var conversation = new Conversation()) {
            var client = client(text -> text.matches(TOKEN));
            assertThatThrownBy(() -> client.prompt().user(EMAIL).advisors(IncognitoAdvisor.conversation(conversation))
                    .stream().content().blockLast(TIMEOUT)).isInstanceOf(IllegalStateException.class);
            assertThat(conversation.history()).isEmpty();
            assertThat(conversation.referencesFor("EMAIL", EMAIL)).isEmpty();
            try (var available = conversation.begin()) {
                available.checkActive();
            }
        }
    }

    @Test
    void rejectsTruncationAndDoesNotLeaveAStagedApplicationId() {
        replies = prompt -> Flux.just(answer("partial", "length"));
        try (var conversation = new Conversation()) {
            var client = client(text -> text.matches("<PERSON:[a-f0-9]{32}>"));
            assertThatThrownBy(() -> client.prompt().user("Ana").advisors(IncognitoAdvisor.conversation(conversation,
                    IdentityBinding.person(0, 3, "local-id"))).call().content()).isInstanceOf(IllegalStateException.class);
            assertThat(conversation.history()).isEmpty();
            assertThatThrownBy(() -> conversation.personToken("local-id")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsASecondTurnDuringReviewAndReleasesOnDisposal() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var exited = new CountDownLatch(1);
        var client = client(text -> {
            entered.countDown();
            try {
                return release.await(5, TimeUnit.SECONDS);
            }
            catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                return true;
            }
            finally {
                exited.countDown();
            }
        });
        try (var conversation = new Conversation()) {
            var binding = IncognitoAdvisor.conversation(conversation);
            var subscription = client.prompt().user(EMAIL).advisors(binding).stream().content().subscribe();
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> client.prompt().user(EMAIL).advisors(binding).call().content())
                        .isInstanceOf(IllegalStateException.class);
            }
            finally {
                subscription.dispose();
                release.countDown();
            }
            assertThat(exited.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(requests).isEmpty();
            assertThat(conversation.history()).isEmpty();
            client.prompt().user(EMAIL).advisors(binding).call().content();
            assertThat(requests).hasSize(1);
        }
    }

    @Test
    void checksLifetimeAfterReviewAndRejectsArbitraryContextOrMessageInjection() {
        try (var conversation = new Conversation()) {
            var binding = IncognitoAdvisor.conversation(conversation);
            var client = client(text -> {
                conversation.close();
                return true;
            });
            assertThatThrownBy(() -> IncognitoAdvisor.withHistory(conversation, -1))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> client.prompt().user(EMAIL).advisors(binding)
                    .advisors(spec -> spec.param("private", EMAIL)).call().content())
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> client.prompt().messages(new UserMessage(EMAIL), new UserMessage(EMAIL))
                    .advisors(binding).call().content()).isInstanceOf(IllegalStateException.class);
            assertThat(conversation.isClosed()).isFalse();
            assertThatThrownBy(() -> client.prompt().user(EMAIL).advisors(binding).call().content())
                    .isInstanceOf(IllegalStateException.class);
            assertThat(conversation.isClosed()).isTrue();
            assertThat(requests).isEmpty();
        }
    }

    @Test
    void replaysConfirmedReferencesOnlyOnExplicitRequestAndReviewsTheProjection() {
        try (var conversation = new Conversation()) {
            var reviews = new CopyOnWriteArrayList<String>();
            var client = client(text -> reviews.add(text) && text.matches("<PERSON:[0-9a-f]{32}>"));
            client.prompt().user("João Silva").advisors(IncognitoAdvisor.conversation(conversation,
                    IdentityBinding.person(0, 10, "first"))).call().content();
            var secondBinding = IdentityBinding.person(0, 12, "second");
            client.prompt().user("João Pereira").advisors(IncognitoAdvisor.conversation(conversation,
                    secondBinding)).call().content();
            client.prompt().user("João").advisors(IncognitoAdvisor.conversation(conversation)).call().content();
            var original = conversation.history();
            var shortName = original.getLast();
            var second = conversation.personToken("second");
            assertThat(conversation.snapshot().mentions().get(shortName).resolved()).isEmpty();
            conversation.confirmByApplicationId(shortName, "second");
            client.prompt().user("João Pereira").advisors(IncognitoAdvisor.withHistory(conversation, 1,
                    secondBinding)).call().content();
            assertThat(requests.getLast().getInstructions()).extracting(Message::getText)
                    .containsExactly(shortName, second);
            reviews.clear();
            client.prompt().user("João Pereira").advisors(IncognitoAdvisor.withConfirmedHistory(conversation, 2,
                    secondBinding)).stream().content().blockLast(TIMEOUT);
            assertThat(reviews).containsExactly(second, second, second);
            assertThat(requests.getLast().getInstructions()).extracting(Message::getText)
                    .containsExactly(second, second, second);
            assertThat(conversation.history().subList(0, 3)).isEqualTo(original);
            assertThat(requests).hasSize(5).allSatisfy(prompt ->
                    assertThat(prompt.getContents()).doesNotContain("João", "Pereira", "first", "second"));
            assertThatThrownBy(() -> conversation.restore(second, java.util.Set.of(shortName)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void preventsReplayOfAnEarlierMissRecognizedByTheNewTurn() {
        try (var conversation = new Conversation()) {
            try (var turn = conversation.begin()) {
                turn.protect("Dose for Ana " + EMAIL, Detector.baseline(), List.of());
                turn.commit();
            }
            var reviewCount = new AtomicInteger();
            var client = client(text -> reviewCount.incrementAndGet() > 0);
            var anchor = IdentityBinding.person(0, 3, "resident");
            assertThatThrownBy(() -> client.prompt().user("Ana").advisors(IncognitoAdvisor.withHistory(
                    conversation, 1, anchor)).call().content()).isInstanceOfSatisfying(DispatchRejectedException.class,
                            failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.DETECTION_FAILED));
            assertThat(requests).isEmpty();
            assertThat(reviewCount).hasValue(0);
            assertThat(conversation.history()).hasSize(1);
            assertThat(conversation.referencesFor("PERSON", "Ana")).isEmpty();
        }
    }

    @Test
    void stopsARevokedStreamBeforeForwardingTheNextChunk() throws Exception {
        try (var store = new ConversationStore(Duration.ofMinutes(1), 2, 3, 10)) {
            var conversation = store.get("local", "thread");
            var frames = Sinks.many().unicast().<ChatResponse>onBackpressureBuffer();
            replies = prompt -> frames.asFlux();
            var received = new CopyOnWriteArrayList<String>();
            var first = new CountDownLatch(1);
            var result = client(text -> text.matches(TOKEN)).prompt().user(EMAIL)
                    .advisors(IncognitoAdvisor.conversation(conversation)).stream().content()
                    .doOnNext(text -> {
                        received.add(text);
                        first.countDown();
                    }).then().toFuture();
            assertThat(frames.tryEmitNext(answer("first", ""))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
            store.remove("local", "thread");
            assertThat(frames.tryEmitNext(answer("must not arrive", "stop"))).isEqualTo(Sinks.EmitResult.OK);
            assertThatThrownBy(() -> result.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(received).containsExactly("first");
            assertThat(store.get("local", "thread").history()).isEmpty();
        }
    }
}

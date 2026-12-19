package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

import incognito.Detector;
import incognito.Scope;
import incognito.springai.DispatchRejectedException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtectedChatPublicationTests {

    private static final String EMAIL = "review@example.org";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    @ProtectedPrompt("{name} ({email})")
    record Contact(@Sensitive("PERSON") String name, @Sensitive("EMAIL") String email) {}

    private final ConcurrentLinkedQueue<String> prompts = new ConcurrentLinkedQueue<>();
    private Consumer<String> checkPublished = ignored -> {};
    private final ProtectedChat chat = new ProtectedChat(new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
            checkPublished.accept(prompt.getContents());
            prompts.add(prompt.getContents());
            return new ChatResponse(List.of());
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            checkPublished.accept(prompt.getContents());
            prompts.add(prompt.getContents());
            return Flux.empty();
        }
    });

    private void reviewed(Scope scope, boolean stream, Predicate<String> review) {
        Detector detector = text -> {
            assertThat(Thread.holdsLock(scope)).isFalse();
            return List.of();
        };
        if (stream) {
            chat.streamReviewed(scope, EMAIL, detector, review).blockLast(TIMEOUT);
        }
        else {
            chat.callReviewed(scope, EMAIL, detector, review);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedReviewPreservesOnlyTheEarlierReference(boolean stream) {
        try (var scope = new Scope()) {
            var original = scope.issue("EMAIL", EMAIL);
            for (var reason : List.of(Reason.REVIEW_DENIED, Reason.REVIEW_FAILED)) {
                assertThatThrownBy(() -> reviewed(scope, stream, candidate -> {
                    if (reason == Reason.REVIEW_FAILED) {
                        throw new IllegalArgumentException(candidate);
                    }
                    return false;
                })).isInstanceOfSatisfying(DispatchRejectedException.class,
                        failure -> assertThat(failure.reason()).isEqualTo(reason)).hasNoCause();
                assertThat(scope.referencesFor("EMAIL", EMAIL)).containsExactly(original);
                assertThat(scope.restore(original, Set.of(original))).isEqualTo(EMAIL);
            }
            assertThat(prompts).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void publishesOnlyAfterReviewAndBeforeDispatch(boolean stream) {
        try (var scope = new Scope()) {
            checkPublished = token -> assertThat(scope.referencesFor("EMAIL", EMAIL)).containsExactly(token);
            reviewed(scope, stream, candidate -> {
                assertThat(Thread.holdsLock(scope)).isFalse();
                assertThat(scope.referencesFor("EMAIL", EMAIL)).isEmpty();
                assertThatThrownBy(() -> scope.restore(candidate, Set.of(candidate)))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(prompts).isEmpty();
                return candidate.matches("<EMAIL:[0-9a-f]{32}>");
            });
            assertThat(prompts).hasSize(1);
            assertThat(scope.referencesFor("EMAIL", EMAIL)).containsExactly(prompts.element());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void previouslyClosedScopeKeepsItsDetectionFailureReason(boolean stream) {
        var scope = new Scope();
        scope.close();
        assertThatThrownBy(() -> reviewed(scope, stream, candidate -> {
            throw new AssertionError("Review must not run");
        })).isInstanceOfSatisfying(DispatchRejectedException.class,
                failure -> assertThat(failure.reason()).isEqualTo(Reason.DETECTION_FAILED)).hasNoCause();
        assertThat(prompts).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void closingDuringReviewStopsDispatch(boolean stream) {
        try (var scope = new Scope()) {
            assertThatThrownBy(() -> reviewed(scope, stream, candidate -> {
                scope.close();
                return true;
            })).isInstanceOf(IllegalStateException.class).hasMessage("Scope closed");
            assertThat(prompts).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reservedTokenInLaterFieldLeavesNoEarlierField(boolean stream) {
        try (var scope = new Scope()) {
            var original = scope.issue("EMAIL", EMAIL);
            var invalid = new Contact("First", original);
            assertThatThrownBy(() -> {
                if (stream) {
                    chat.stream(scope, invalid).blockLast(TIMEOUT);
                }
                else {
                    chat.call(scope, invalid);
                }
            }).isInstanceOf(IllegalArgumentException.class);
            assertThat(scope.referencesFor("PERSON", "First")).isEmpty();
            assertThat(scope.referencesFor("EMAIL", EMAIL)).containsExactly(original);
            assertThat(prompts).isEmpty();
        }
    }

    @Test
    void overlappingApprovalSurvivesAnEarlierReviewBeingDenied() throws Exception {
        var pending = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor(); var scope = new Scope()) {
            var rejected = executor.submit(() -> assertThatThrownBy(() -> reviewed(scope, false, candidate -> {
                pending.countDown();
                try {
                    assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
                }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
                return false;
            })).isInstanceOfSatisfying(DispatchRejectedException.class,
                    failure -> assertThat(failure.reason()).isEqualTo(Reason.REVIEW_DENIED)));
            try {
                assertThat(pending.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(scope.referencesFor("EMAIL", EMAIL)).isEmpty();
                reviewed(scope, true, candidate -> candidate.matches("<EMAIL:[0-9a-f]{32}>"));
            }
            finally {
                release.countDown();
            }
            rejected.get(5, TimeUnit.SECONDS);
            assertThat(prompts).hasSize(1);
            assertThat(scope.referencesFor("EMAIL", EMAIL)).containsExactly(prompts.element());
        }
    }
}

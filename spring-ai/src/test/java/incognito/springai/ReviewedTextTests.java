package incognito.springai;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewedTextTests {

    @Test
    void appliesTheUnionOfOverlappingFindingsBeforeReview() {
        try (var scope = new Scope()) {
            var detector = Detector.pattern("PERSON", Pattern.compile("Ana|maria"));
            var chat = new ProtectedChat(prompt -> {
                assertThat(prompt.getContents()).matches("<PERSON:[0-9a-f]{32}> <SENSITIVE:[0-9a-f]{32}>");
                return new ChatResponse(List.of());
            });
            chat.callReviewed(scope, "Ana maria@example.org", detector, text -> !text.contains("maria"));
        }
    }

    @Test
    void preventsDispatchWhenDetectionOrReviewFails() {
        var calls = new AtomicInteger();
        var chat = new ProtectedChat(prompt -> {
            calls.incrementAndGet();
            return new ChatResponse(List.of());
        });
        try (var scope = new Scope()) {
            var detector = Detector.baseline();
            assertThatThrownBy(() -> chat.callReviewed(scope, "João", detector, text -> true))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> chat.callReviewed(scope, "a@example.org", detector, text -> false))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> chat.streamReviewed(scope, "a@example.org", detector, text -> false).blockLast())
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> chat.callReviewed(scope, "a@example.org", text -> {
                throw new IllegalStateException();
            }, text -> true)).isInstanceOf(IllegalStateException.class);
            assertThat(calls.get()).isZero();
        }
    }

    @Test
    void offloadsStreamingDetectionAndSanitizesReviewErrorsOnBothPaths() {
        try (var scope = new Scope()) {
            var thread = new AtomicReference<Thread>();
            Detector detector = text -> {
                thread.set(Thread.currentThread());
                return List.of();
            };
            Predicate<String> review = candidate -> {
                throw new IllegalArgumentException(candidate);
            };
            var chat = new ProtectedChat(prompt -> {
                throw new AssertionError("Unexpected model call");
            });
            var raw = "secret a@example.org";
            assertThatThrownBy(() -> chat.callReviewed(scope, raw, detector, review))
                    .hasMessage("Local dispatch review failed").hasNoCause();
            assertThat(thread.get()).isSameAs(Thread.currentThread());
            assertThatThrownBy(() -> chat.streamReviewed(scope, raw, detector, review).blockLast())
                    .hasMessage("Local dispatch review failed").hasNoCause();
            assertThat(thread.get()).isNotNull().isNotSameAs(Thread.currentThread());
        }
    }
}

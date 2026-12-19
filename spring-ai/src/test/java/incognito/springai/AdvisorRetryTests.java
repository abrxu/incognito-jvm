package incognito.springai;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class AdvisorRetryTests {

    private final LinkedBlockingQueue<String> outbound = new LinkedBlockingQueue<>();

    private final ChatModel model = new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
            outbound.add(prompt.getContents());
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }
    };

    private final ChatClient client = IncognitoAdvisor.builder(model, Detector.baseline(), text -> false).build();

    @Test
    void neverDispatchesRejectedTextOnCallSpecReuse() {
        var response = client.prompt().user("secret@example.org").call();
        assertThatThrownBy(response::content).isInstanceOf(IllegalStateException.class);
        var failure = catchThrowable(response::content);
        assertThat(outbound).isEmpty();
        assertThat(failure).isNotNull();
    }

    @Test
    void neverDispatchesRejectedTextOnResubscription() {
        var stream = client.prompt().user("secret@example.org").stream().content();
        var failure = catchThrowable(() -> stream.retry(1).blockLast(Duration.ofSeconds(5)));
        assertThat(outbound).isEmpty();
        assertThat(failure).isNotNull();
    }

    @Test
    void refusesAnotherSubscriberWhileTheFirstReviewIsStillPending() throws Exception {
        var reviewing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = new AtomicBoolean(true);
        var guarded = IncognitoAdvisor.builder(model, Detector.baseline(), text -> {
            if (first.compareAndSet(true, false)) {
                reviewing.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("Review timed out");
                    }
                }
                catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
            }
            return false;
        }).build();
        var stream = guarded.prompt().user("secret@example.org").stream().content();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var original = executor.submit(() -> catchThrowable(stream::blockLast));
            try {
                assertThat(reviewing.await(5, TimeUnit.SECONDS)).isTrue();
                var failure = catchThrowable(() -> stream.blockLast(Duration.ofSeconds(5)));
                assertThat(outbound).isEmpty();
                assertThat(failure).isNotNull();
            }
            finally {
                release.countDown();
            }
            assertThat(original.get(5, TimeUnit.SECONDS)).isNotNull();
            assertThat(outbound).isEmpty();
        }
    }

    @Test
    void propagatesCancellationWithoutDispatchingTheOriginalOnReuse() {
        var cancelled = new AtomicBoolean();
        var streaming = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("Unexpected synchronous fallback");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.just(model.call(prompt)).concatWith(Flux.never())
                        .doOnCancel(() -> cancelled.set(true));
            }
        };
        var guarded = IncognitoAdvisor.builder(streaming, Detector.baseline(),
                text -> text.matches("<EMAIL:[0-9a-f]{32}>")).build();
        var stream = guarded.prompt().user("secret@example.org").stream().content();
        assertThat(stream.take(1).blockLast(Duration.ofSeconds(5))).isEqualTo("ok");
        assertThat(cancelled).isTrue();
        assertThat(outbound).hasSize(1);
        stream.take(1).onErrorComplete(IllegalStateException.class).blockLast(Duration.ofSeconds(5));
        assertThat(outbound).allMatch(text -> text.matches("<EMAIL:[0-9a-f]{32}>"));
    }

    @Test
    void cancellingWhileReviewingPreventsLateDispatchAndRetryBypass() throws Exception {
        var reviewing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var guarded = IncognitoAdvisor.builder(model, Detector.baseline(), text -> {
            reviewing.countDown();
            try {
                return release.await(5, TimeUnit.SECONDS);
            }
            catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                return true;
            }
            finally {
                finished.countDown();
            }
        }).build();
        var stream = guarded.prompt().user("secret@example.org").stream().content();
        var subscription = stream.subscribe();
        try {
            assertThat(reviewing.await(5, TimeUnit.SECONDS)).isTrue();
        }
        finally {
            subscription.dispose();
            release.countDown();
        }
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(outbound.poll(250, TimeUnit.MILLISECONDS)).isNull();
        var failure = catchThrowable(() -> stream.blockLast(Duration.ofSeconds(5)));
        assertThat(outbound).isEmpty();
        assertThat(failure).isNotNull();
    }
}

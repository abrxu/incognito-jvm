package incognito;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationStoreTests {

    private static final Duration TTL = Duration.ofMinutes(10);

    @Test
    void isolatesExactTuplesWithoutDelimiterCollisions() {
        try (var store = new ConversationStore(TTL, 6, 10, 50)) {
            var original = store.get("a:b", "c");
            assertThat(store.get("a:b", "c")).isSameAs(original);
            assertThat(store.get("a", "b:c")).isNotSameAs(original);
            assertThat(store.get("a:b", "c ")).isNotSameAs(original);
            assertThat(store.get("A:b", "c")).isNotSameAs(original);
            assertThat(store.size()).isEqualTo(4);
        }
    }

    @Test
    void refusesNewUsersAtCapacityWithoutInvalidatingExistingConversations() {
        try (var store = new ConversationStore(TTL, 1, 10, 50)) {
            var original = store.get("alice", "one");
            assertThatThrownBy(() -> store.get("bob", "two"))
                    .hasMessage("Conversation capacity reached");
            assertThat(store.get("alice", "one")).isSameAs(original);
            assertThat(store.remove("bob", "one")).isFalse();
            assertThat(original.isClosed()).isFalse();
            assertThat(store.remove("alice", "one")).isTrue();
            assertThat(original.isClosed()).isTrue();
            assertThat(store.get("bob", "two").isClosed()).isFalse();
        }
    }

    @Test
    void fixedExpiryProtectsHeldHandlesAndAllowsCapacityReclamationAcrossClockOverflow() {
        var nanos = new AtomicLong(Long.MAX_VALUE - 5);
        try (var store = new ConversationStore(Duration.ofNanos(10), 2, 10, 50, nanos::get)) {
            var held = store.get("alice", "one");
            var idle = store.get("bob", "two");
            nanos.addAndGet(9);
            assertThat(store.get("alice", "one")).isSameAs(held);
            nanos.incrementAndGet();
            assertThatThrownBy(held::begin).isInstanceOf(IllegalStateException.class);
            assertThat(held.isClosed()).isTrue();
            assertThat(store.get("alice", "one")).isNotSameAs(held);
            assertThat(store.get("carol", "three")).isNotSameAs(idle);
            assertThat(idle.isClosed()).isTrue();
            assertThat(store.size()).isEqualTo(2);
        }
    }

    @Test
    void expiresAnActiveTurnBeforeCommitAndStartsFreshOnNextLookup() {
        var clock = new AtomicLong();
        try (var store = new ConversationStore(TTL, 1, 1, 1, clock::get)) {
            var first = store.get("alice", "one");
            try (var turn = first.begin()) {
                clock.addAndGet(TTL.toNanos());
                assertThatThrownBy(turn::commit).hasMessage("Conversation closed");
                var replacement = store.get("alice", "one");
                assertThat(replacement).isNotSameAs(first);
                assertThat(replacement.history()).isEmpty();
            }
        }
    }

    @Test
    void closesHandlesAndNeverReopensAfterShutdown() {
        var store = new ConversationStore(TTL, 1, 10, 50);
        var first = store.get("alice", "one");
        first.close();
        var second = store.get("alice", "one");
        assertThat(second).isNotSameAs(first);
        store.close();
        store.close();
        assertThat(second.isClosed()).isTrue();
        assertThatThrownBy(() -> store.get("alice", "one")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.remove("alice", "one")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void concurrentCreationReturnsExactlyOneHandleForTheSameKey() throws Exception {
        try (var store = new ConversationStore(TTL, 1, 10, 50);
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var results = new ArrayList<Future<Conversation>>();
            for (int i = 0; i < 32; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return store.get("alice", "one");
                }));
            }
            start.countDown();
            var first = results.getFirst().get(5, TimeUnit.SECONDS);
            for (var result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isSameAs(first);
            }
            assertThat(store.size()).isOne();
        }
    }

    @Test
    void rejectsInvalidBoundsAndBlankKeysWithoutRetainingData() {
        assertThatThrownBy(() -> new ConversationStore(Duration.ZERO, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConversationStore(Duration.ofSeconds(Long.MAX_VALUE), 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConversationStore(TTL, 0, 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConversationStore(TTL, 1, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConversationStore(TTL, 1, 1, -1)).isInstanceOf(IllegalArgumentException.class);
        try (var store = new ConversationStore(TTL, 1, 1, 1)) {
            assertThatThrownBy(() -> store.get(" ", "private")).hasMessageNotContaining("private");
            assertThatThrownBy(() -> store.get("private", null)).hasMessageNotContaining("private");
            assertThat(store.size()).isZero();
        }
    }
}

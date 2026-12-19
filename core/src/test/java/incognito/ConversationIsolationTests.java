package incognito;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConversationIsolationTests {

    private static final int PRINCIPALS = 64;
    private static final int TURNS = 20;
    private static final String THREAD = "shared-thread";
    private static final String ACCOUNT = "shared-account";
    private static final String PERSON = "Ana Lima";
    private static final String EMAIL = "ana@example.org";
    private static final String CONTACT = PERSON + " " + EMAIL;
    private static final Detector DETECTOR = Detector.baseline();
    private static final List<IdentityBinding> BINDINGS = List.of(
            IdentityBinding.person(0, PERSON.length(), ACCOUNT),
            IdentityBinding.attribute("EMAIL", PERSON.length() + 1, CONTACT.length(), ACCOUNT, "HAS_EMAIL"));

    private record Session(Conversation handle, String person, String email) {}

    @Test
    void isolatesIdenticalConversationsAcrossConcurrentPrincipals() throws Exception {
        try (var store = new ConversationStore(Duration.ofMinutes(1), PRINCIPALS, TURNS, 3, () -> 0L)) {
            var sessions = parallel(PRINCIPALS, index -> exercise(store, principal(index)));
            assertThat(store.size()).isEqualTo(PRINCIPALS);
            assertThat(sessions).extracting(Session::handle).doesNotHaveDuplicates();
            assertThat(sessions).extracting(Session::person).doesNotHaveDuplicates();
            assertThat(sessions).extracting(Session::email).doesNotHaveDuplicates();
            assertThrows(IllegalStateException.class, () -> store.get("overflow", THREAD));

            var denials = parallel(PRINCIPALS, index -> rejectForeignTokens(sessions.get(index), sessions));
            assertThat(denials).containsOnly(2 * (PRINCIPALS - 1));

            var removals = parallel(PRINCIPALS, index -> store.remove(principal(index), THREAD));
            assertThat(removals).containsOnly(true);
            assertThat(store.size()).isZero();
            assertThat(sessions).allSatisfy(session -> {
                assertThat(session.handle().isClosed()).isTrue();
                assertThrows(IllegalStateException.class, session.handle()::history);
            });
        }
    }

    private static String principal(int index) {
        return "principal-" + index;
    }

    private static Session exercise(ConversationStore store, String principal) {
        var handle = store.get(principal, THREAD);
        var empty = handle.snapshot();
        for (int index = 0; index < TURNS; index++) {
            assertThat(store.get(principal, THREAD)).isSameAs(handle);
            var previous = handle.history();
            if (index % 4 == 0) {
                discardDraft(handle);
            }
            try (var turn = handle.begin()) {
                String protectedText = turn.protect(CONTACT, DETECTOR, BINDINGS);
                assertThat(protectedText).matches("<PERSON:[a-f0-9]{32}> <EMAIL:[a-f0-9]{32}>");
                assertThat(turn.replay(TURNS, Conversation.HistoryView.AS_RECORDED)).isEqualTo(previous);
                assertThat(handle.history()).isEqualTo(previous);
                turn.commit();
                assertThat(handle.history()).hasSize(index + 1).containsOnly(protectedText);
            }
            assertThat(previous).hasSize(index);
            assertThat(empty.edges()).isEmpty();
        }
        assertThrows(IllegalStateException.class, handle::begin);
        String person = handle.personToken(ACCOUNT);
        var emails = handle.referencesFor("EMAIL", EMAIL);
        assertThat(emails).hasSize(1);
        String email = emails.iterator().next();
        var snapshot = handle.snapshot();
        assertThat(snapshot.edges()).containsExactly(new Scope.Edge(person, "HAS_EMAIL", email));
        assertThrows(UnsupportedOperationException.class, snapshot.edges()::clear);
        assertThrows(UnsupportedOperationException.class, snapshot.mentions()::clear);
        assertThrows(UnsupportedOperationException.class, handle.history()::clear);
        assertThat(handle.restore(handle.history().getFirst(), Set.of(person, email))).isEqualTo(CONTACT);
        return new Session(handle, person, email);
    }

    private static void discardDraft(Conversation handle) {
        var before = handle.snapshot();
        try (var draft = handle.begin()) {
            draft.protect("Rui Dias", DETECTOR, List.of(IdentityBinding.person(0, 8, "draft")));
        }
        assertThat(handle.snapshot()).isEqualTo(before);
        assertThat(handle.referencesFor("PERSON", "Rui Dias")).isEmpty();
        assertThrows(IllegalArgumentException.class, () -> handle.personToken("draft"));
    }

    private static int rejectForeignTokens(Session owner, List<Session> sessions) {
        int denied = 0;
        for (var foreign : sessions) {
            if (foreign != owner) {
                for (String token : List.of(foreign.person(), foreign.email())) {
                    assertThrows(IllegalArgumentException.class, () -> owner.handle().restore(token, Set.of(token)));
                    denied++;
                }
            }
        }
        return denied;
    }

    @Test
    void admitsExactlyOneConcurrentTurnUntilItCloses() throws Exception {
        try (var store = new ConversationStore(Duration.ofMinutes(1), 1, 1, 2, () -> 0L)) {
            var attempts = parallel(2, index -> {
                var handle = store.get(ACCOUNT, THREAD);
                try {
                    return handle.begin();
                }
                catch (IllegalStateException blocked) {
                    return null;
                }
            });
            var winners = attempts.stream().filter(Objects::nonNull).toList();
            assertThat(winners).hasSize(1);
            var winner = winners.getFirst();
            winner.checkActive();
            var handle = store.get(ACCOUNT, THREAD);
            assertThrows(IllegalStateException.class, handle::begin);
            winner.close();
            try (var retry = handle.begin()) {
                assertThrows(IllegalStateException.class, winner::commit);
                winner.close();
                retry.checkActive();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void expiryInvalidatesAStagedTurnOnEitherSideOfReplay(boolean beforeReplay) {
        var clock = new AtomicLong();
        try (var store = new ConversationStore(Duration.ofNanos(100), 1, 2, 2, clock::get)) {
            var original = store.get(ACCOUNT, THREAD);
            var oldText = commitContact(original);
            clock.set(99);
            try (var stale = original.begin()) {
                assertThat(stale.protect(CONTACT, DETECTOR, BINDINGS)).isEqualTo(oldText);
                if (!beforeReplay) {
                    assertThat(stale.replay(1, Conversation.HistoryView.AS_RECORDED)).containsExactly(oldText);
                }
                clock.set(100);
                if (beforeReplay) {
                    assertThrows(IllegalStateException.class, () -> stale.replay(1, Conversation.HistoryView.AS_RECORDED));
                }
                assertThrows(IllegalStateException.class, stale::commit);
                var replacement = store.get(ACCOUNT, THREAD);
                assertThat(replacement).isNotSameAs(original);
                assertThat(replacement.history()).isEmpty();
                var freshText = commitContact(replacement);
                assertThat(freshText).isNotEqualTo(oldText);
                stale.close();
                original.close();
                assertThat(store.get(ACCOUNT, THREAD)).isSameAs(replacement);
                assertThat(replacement.history()).containsExactly(freshText);
                assertThrows(IllegalArgumentException.class, () -> replacement.restore(oldText, Set.of(oldText.split(" "))));
            }
        }
    }

    @Test
    void removalWhileDetectingCannotResurrectOrOverwriteAReplacement() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var detectorFinished = new AtomicBoolean();
        try (var store = new ConversationStore(Duration.ofMinutes(1), 1, 2, 2, () -> 0L);
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var original = store.get(ACCOUNT, THREAD);
            var oldText = commitContact(original);
            try (var stale = original.begin()) {
                var detection = executor.submit(() -> assertThrows(IllegalStateException.class, () ->
                        stale.protect(CONTACT, text -> {
                            entered.countDown();
                            await(release);
                            var hits = DETECTOR.detect(text);
                            detectorFinished.set(true);
                            return hits;
                        }, BINDINGS)));
                Conversation replacement;
                String freshText;
                try {
                    await(entered);
                    assertThat(store.remove(ACCOUNT, THREAD)).isTrue();
                    replacement = store.get(ACCOUNT, THREAD);
                    freshText = commitContact(replacement);
                }
                finally {
                    release.countDown();
                }
                var failure = detection.get(30, TimeUnit.SECONDS);
                assertThat(detectorFinished).isTrue();
                assertThat(failure).hasMessage("Conversation closed");
                assertThrows(IllegalStateException.class, stale::checkActive);
                assertThrows(IllegalStateException.class, stale::commit);
                assertThat(freshText).isNotEqualTo(oldText);
                assertThat(replacement.history()).containsExactly(freshText);
                assertThat(store.get(ACCOUNT, THREAD)).isSameAs(replacement);
            }
        }
    }

    @Test
    void lateCleanupAfterExpiryCannotRemoveTheReplacementOrAnotherPrincipal() {
        var clock = new AtomicLong();
        try (var store = new ConversationStore(Duration.ofNanos(10), 2, 1, 2, clock::get)) {
            var expired = store.get(ACCOUNT, THREAD);
            commitContact(expired);
            clock.set(10);
            var replacement = store.get(ACCOUNT, THREAD);
            var other = store.get("other", THREAD);
            assertThat(expired.isClosed()).isTrue();
            try (var active = replacement.begin()) {
                String fresh = active.protect(CONTACT, DETECTOR, BINDINGS);
                assertThat(store.remove(ACCOUNT, THREAD, expired)).isFalse();
                assertThat(store.remove("other", THREAD, replacement)).isFalse();
                active.commit();
                assertThat(replacement.history()).containsExactly(fresh);
            }
            assertThat(store.get("other", THREAD)).isSameAs(other);
            assertThat(store.remove(ACCOUNT, THREAD, replacement)).isTrue();
            assertThat(replacement.isClosed()).isTrue();
            assertThat(store.remove(ACCOUNT, THREAD, replacement)).isFalse();
            assertThat(store.size()).isOne();
            assertThat(other.isClosed()).isFalse();
        }
    }

    @Test
    void aReferenceOverflowDoesNotConsumeTheLastTurnOrEvictCommittedMappings() {
        try (var store = new ConversationStore(Duration.ofMinutes(1), 1, 2, 2, () -> 0L)) {
            var handle = store.get(ACCOUNT, THREAD);
            var previous = commitContact(handle);
            var snapshot = handle.snapshot();
            try (var attempt = handle.begin()) {
                assertThrows(IllegalStateException.class, () -> attempt.protect("Rui Dias", DETECTOR,
                        List.of(IdentityBinding.person(0, 8, "draft"))));
            }
            assertThat(handle.snapshot()).isEqualTo(snapshot);
            assertThat(handle.history()).containsExactly(previous);
            assertThrows(IllegalArgumentException.class, () -> handle.personToken("draft"));
            assertThat(commitContact(handle)).isEqualTo(previous);
            assertThrows(IllegalStateException.class, handle::begin);
        }
    }

    private static String commitContact(Conversation handle) {
        try (var turn = handle.begin()) {
            var result = turn.protect(CONTACT, DETECTOR, BINDINGS);
            turn.commit();
            return result;
        }
    }

    private static <T> List<T> parallel(int workers, IntFunction<T> action) throws Exception {
        var ready = new CountDownLatch(workers);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = IntStream.range(0, workers).mapToObj(index -> (Callable<T>) () -> {
                ready.countDown();
                await(ready);
                return action.apply(index);
            }).toList();
            var results = new ArrayList<T>();
            for (var future : executor.invokeAll(tasks, 60, TimeUnit.SECONDS)) {
                results.add(future.get());
            }
            return results;
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        }
        catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interruption);
        }
    }
}

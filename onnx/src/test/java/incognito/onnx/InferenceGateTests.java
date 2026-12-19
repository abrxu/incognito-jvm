package incognito.onnx;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import incognito.Detector.Hit;
import incognito.onnx.InferenceObserver.Outcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InferenceGateTests {

    private static final List<Hit> HITS = List.of(new Hit("PERSON", 0, 4));
    private static final Duration LONG_WAIT = Duration.ofSeconds(30);

    @Test
    void validatesLimitsWithoutStartingNativeInference() {
        assertThat(new InferenceLimits(2)).isEqualTo(new InferenceLimits(2, 16, Duration.ofSeconds(1)));
        assertThatThrownBy(() -> new InferenceLimits(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InferenceLimits(1, -1, LONG_WAIT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InferenceLimits(1, 1, Duration.ofNanos(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InferenceLimits(1, 1, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new InferenceRejectedException(Outcome.SUCCESS)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void threadCountIsPositiveAndIndependentOfAdmissionLimits() {
        var limits = new InferenceLimits(3, 4, LONG_WAIT);
        assertThat(new InferenceLimits(1).intraOpThreads()).isEqualTo(2);
        assertThat(limits.withIntraOpThreads(1)).isEqualTo(new InferenceLimits(3, 4, LONG_WAIT, 1));
        assertThat(limits.intraOpThreads()).isEqualTo(2);
        for (int count : List.of(0, -1)) {
            assertThatThrownBy(() -> limits.withIntraOpThreads(count))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("intra-op");
        }
    }

    @Test
    void rejectsWithoutExecutingWhenQueueingIsDisabledOrTimesOut() {
        checkRejection(new InferenceLimits(1, 0, LONG_WAIT), Outcome.QUEUE_FULL);
        checkRejection(new InferenceLimits(1, 1, Duration.ZERO), Outcome.QUEUE_FULL);
        checkRejection(new InferenceLimits(1, 1, Duration.ofMillis(2)), Outcome.TIMEOUT);
    }

    private static void checkRejection(InferenceLimits limits, Outcome expected) {
        var outcomes = new ArrayList<Outcome>();
        var gate = new InferenceGate(limits, (outcome, wait, execution, count) -> {
            outcomes.add(outcome);
            assertThat(wait).isNotNegative();
            if (outcome != Outcome.SUCCESS) {
                assertThat(execution).isZero();
                assertThat(count).isZero();
            }
        });
        gate.run(() -> {
            assertThatThrownBy(() -> gate.run(() -> { throw new AssertionError(); }))
                    .isInstanceOfSatisfying(InferenceRejectedException.class, error -> assertThat(error.outcome()).isEqualTo(expected));
            assertThat(gate.active()).isOne();
            assertThat(gate.pending()).isZero();
            return HITS;
        });
        assertThat(gate.run(() -> HITS)).isEqualTo(HITS);
        assertThat(outcomes).containsExactly(expected, Outcome.SUCCESS, Outcome.SUCCESS);
    }

    @Test
    void observerRunsAfterReleaseAndCannotChangeSuccessOrFailure() {
        var outcomes = new ArrayList<Outcome>();
        var current = new AtomicReference<InferenceGate>();
        var gate = new InferenceGate(new InferenceLimits(1), (outcome, wait, execution, count) -> {
            outcomes.add(outcome);
            assertThat(current.get().active()).isZero();
            assertThat(count).isEqualTo(outcome == Outcome.SUCCESS ? 1 : 0);
            assertThat(execution).isNotNegative();
            throw new IllegalStateException("Observer failure");
        });
        current.set(gate);
        var failure = new IllegalArgumentException("Inference failure");
        assertThatThrownBy(() -> gate.run(() -> { throw failure; })).isSameAs(failure);
        assertThat(gate.run(() -> HITS)).isEqualTo(HITS);
        gate.close(() -> {});
        assertThatThrownBy(() -> gate.run(List::of)).isInstanceOf(IllegalStateException.class);
        assertThat(outcomes).containsExactly(Outcome.ERROR, Outcome.SUCCESS, Outcome.CLOSED);
    }

    @Test
    void boundsTheQueueAndLetsTheNextWaiterRunAfterAnInterruption() throws Exception {
        var outcomes = new ConcurrentLinkedQueue<Outcome>();
        var gate = new InferenceGate(new InferenceLimits(1, 2, LONG_WAIT),
                (outcome, wait, execution, count) -> outcomes.add(outcome));
        var interrupted = new FutureTask<>(() -> {
            assertThatThrownBy(() -> gate.run(List::of)).isInstanceOf(IllegalStateException.class)
                    .hasCauseInstanceOf(InterruptedException.class);
            return Thread.currentThread().isInterrupted();
        });
        var next = new FutureTask<>(() -> gate.run(() -> HITS));
        gate.run(() -> {
            var waiter = Thread.startVirtualThread(interrupted);
            awaitPending(gate, 1);
            Thread.startVirtualThread(next);
            awaitPending(gate, 2);
            assertThatThrownBy(() -> gate.run(List::of)).isInstanceOf(InferenceRejectedException.class);
            waiter.interrupt();
            awaitPending(gate, 1);
            return HITS;
        });
        assertThat(interrupted.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(next.get(5, TimeUnit.SECONDS)).isEqualTo(HITS);
        assertThat(gate.active()).isZero();
        assertThat(gate.pending()).isZero();
        assertThat(outcomes).containsExactlyInAnyOrder(Outcome.QUEUE_FULL, Outcome.INTERRUPTED, Outcome.SUCCESS, Outcome.SUCCESS);
    }

    @Test
    void concurrentCallsAfterShutdownAreNeverReportedAsOverload() throws Exception {
        var outcomes = new ConcurrentLinkedQueue<Outcome>();
        var gate = new InferenceGate(new InferenceLimits(1, 0, Duration.ZERO),
                (outcome, wait, execution, count) -> outcomes.add(outcome));
        gate.close(() -> {});
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var jobs = new ArrayList<Future<Void>>();
            for (int task = 0; task < 64; task++) {
                jobs.add(pool.submit(() -> {
                    start.await();
                    assertThatThrownBy(() -> gate.run(List::of)).isInstanceOf(IllegalStateException.class)
                            .hasMessage("Detector closed");
                    return null;
                }));
            }
            start.countDown();
            for (var job : jobs) {
                job.get(5, TimeUnit.SECONDS);
            }
        }
        assertThat(outcomes).hasSize(64).containsOnly(Outcome.CLOSED);
    }

    @Test
    void closingWakesQueuedCallsAndDrainsActiveWorkBeforeReleasingOnce() throws Exception {
        var gate = new InferenceGate(new InferenceLimits(1, 1, LONG_WAIT), InferenceObserver.NOOP);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var cleanup = new AtomicInteger();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var active = pool.submit(() -> gate.run(() -> {
                entered.countDown();
                try {
                    release.await();
                }
                catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return HITS;
            }));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                var pending = pool.submit(() -> gate.run(List::of));
                awaitPending(gate, 1);
                var closing = pool.submit(() -> gate.close(cleanup::incrementAndGet));
                assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
                assertThat(closing.isDone()).isFalse();
                assertThat(cleanup.get()).isZero();
                assertThat(gate.pending()).isZero();
            }
            finally {
                release.countDown();
            }
            assertThat(active.get(5, TimeUnit.SECONDS)).isEqualTo(HITS);
        }
        gate.close(cleanup::incrementAndGet);
        assertThat(cleanup.get()).isOne();
    }

    private static void awaitPending(InferenceGate gate, int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (gate.pending() != expected && System.nanoTime() - deadline < 0) {
            Thread.yield();
        }
        assertThat(gate.pending()).isEqualTo(expected);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void reportsOnlyFinalDetectionsAfterTheEnglishFilter() {
        var counts = new ArrayList<Integer>();
        var directory = Path.of(System.getProperty("incognito.en.directory"));
        try (var detector = new EnglishDetector(directory, new InferenceLimits(1),
                (outcome, wait, execution, count) -> counts.add(count))) {
            assertThat(detector.detect("The HTTP status is 502.")).isEmpty();
            var hits = detector.detect("My name is Casey Miller and my email is casey@example.org.");
            assertThat(hits).isNotEmpty();
            assertThat(counts).containsExactly(0, hits.size());
            assertThat(detector.activeInferences()).isZero();
            assertThat(detector.pendingInferences()).isZero();
        }
    }
}

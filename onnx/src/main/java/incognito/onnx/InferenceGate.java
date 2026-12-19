package incognito.onnx;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import incognito.Detector.Hit;
import incognito.onnx.InferenceObserver.Outcome;

final class InferenceGate {

    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition changed = lock.newCondition();
    private final InferenceLimits limits;
    private final long timeoutNanos;
    private final InferenceObserver observer;
    private volatile int active;
    private volatile int pending;
    private volatile boolean closed;
    private boolean released;

    InferenceGate(InferenceLimits limits, InferenceObserver observer) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.observer = Objects.requireNonNull(observer, "observer");
        this.timeoutNanos = limits.maxPendingInferences() == 0 ? 0 : TimeUnit.NANOSECONDS.convert(limits.queueTimeout());
    }

    int active() {
        return active;
    }

    int pending() {
        return pending;
    }

    List<Hit> run(Supplier<List<Hit>> inference) {
        long start = System.nanoTime();
        Outcome admission;
        try {
            admission = admit(start);
        }
        catch (InterruptedException interrupted) {
            record(Outcome.INTERRUPTED, System.nanoTime() - start, 0, 0);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for local inference", interrupted);
        }
        long admitted = System.nanoTime();
        long wait = admitted - start;
        if (admission != Outcome.SUCCESS) {
            record(admission, wait, 0, 0);
            if (admission == Outcome.CLOSED) {
                throw new IllegalStateException("Detector closed");
            }
            throw new InferenceRejectedException(admission);
        }
        Outcome outcome = Outcome.ERROR;
        int detections = 0;
        try {
            var hits = inference.get();
            detections = hits.size();
            outcome = Outcome.SUCCESS;
            return hits;
        }
        finally {
            long execution = System.nanoTime() - admitted;
            leave();
            record(outcome, wait, execution, detections);
        }
    }

    private Outcome admit(long start) throws InterruptedException {
        if (!lock.tryLock(timeoutNanos, TimeUnit.NANOSECONDS)) {
            if (closed) {
                return Outcome.CLOSED;
            }
            return timeoutNanos == 0 ? Outcome.QUEUE_FULL : Outcome.TIMEOUT;
        }
        try {
            if (closed) {
                return Outcome.CLOSED;
            }
            int freeSlots = limits.maxConcurrentInferences() - active;
            if (freeSlots <= pending) {
                Outcome result = awaitSlot(start);
                if (result != Outcome.SUCCESS) {
                    return result;
                }
            }
            if (timeoutNanos > 0 && System.nanoTime() - start >= timeoutNanos) {
                return Outcome.TIMEOUT;
            }
            active++;
            return Outcome.SUCCESS;
        }
        finally {
            signalNext();
            lock.unlock();
        }
    }

    private Outcome awaitSlot(long start) throws InterruptedException {
        if (pending == limits.maxPendingInferences() || timeoutNanos == 0) {
            return Outcome.QUEUE_FULL;
        }
        pending++;
        try {
            long remaining = timeoutNanos - (System.nanoTime() - start);
            while (remaining > 0) {
                remaining = changed.awaitNanos(remaining);
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                if (closed) {
                    return Outcome.CLOSED;
                }
                if (active < limits.maxConcurrentInferences()) {
                    break;
                }
            }
            return remaining > 0 ? Outcome.SUCCESS : Outcome.TIMEOUT;
        }
        finally {
            pending--;
        }
    }

    private void leave() {
        lock.lock();
        try {
            active--;
            signalNext();
        }
        finally {
            lock.unlock();
        }
    }

    private void signalNext() {
        if (closed && active == 0 && pending == 0) {
            changed.signalAll();
        }
        else if (!closed && pending > 0 && active < limits.maxConcurrentInferences()) {
            changed.signal();
        }
    }

    void close(Runnable cleanup) {
        lock.lock();
        try {
            if (closed) {
                while (!released) {
                    changed.awaitUninterruptibly();
                }
                return;
            }
            closed = true;
            changed.signalAll();
            while (active != 0 || pending != 0) {
                changed.awaitUninterruptibly();
            }
        }
        finally {
            lock.unlock();
        }
        try {
            cleanup.run();
        }
        finally {
            lock.lock();
            try {
                released = true;
                changed.signalAll();
            }
            finally {
                lock.unlock();
            }
        }
    }

    private void record(Outcome outcome, long wait, long execution, int detections) {
        try {
            observer.record(outcome, wait, execution, detections);
        }
        catch (RuntimeException ignored) {
        }
    }
}

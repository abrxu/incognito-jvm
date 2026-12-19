package incognito.onnx;

import java.time.Duration;
import java.util.Objects;

/** Per-session admission limits and the CPU thread budget for each ONNX operation. */
public record InferenceLimits(int maxConcurrentInferences, int maxPendingInferences, Duration queueTimeout,
        int intraOpThreads) {

    public InferenceLimits(int maxConcurrentInferences) {
        this(maxConcurrentInferences, 16, Duration.ofSeconds(1));
    }

    public InferenceLimits(int maxConcurrentInferences, int maxPendingInferences, Duration queueTimeout) {
        this(maxConcurrentInferences, maxPendingInferences, queueTimeout, 2);
    }

    public InferenceLimits {
        if (maxConcurrentInferences < 1 || maxPendingInferences < 0) {
            throw new IllegalArgumentException("Expected positive concurrency and nonnegative queue capacity");
        }
        if (Objects.requireNonNull(queueTimeout, "queueTimeout").isNegative()) {
            throw new IllegalArgumentException("Queue timeout cannot be negative");
        }
        if (intraOpThreads < 1) {
            throw new IllegalArgumentException("Expected a positive intra-op thread count");
        }
    }

    /** Returns a copy with the requested thread count and unchanged admission limits. */
    public InferenceLimits withIntraOpThreads(int threads) {
        return new InferenceLimits(maxConcurrentInferences, maxPendingInferences, queueTimeout, threads);
    }
}

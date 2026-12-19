package incognito.onnx;

import java.time.Duration;
import java.util.Objects;

public record InferenceLimits(int maxConcurrentInferences, int maxPendingInferences, Duration queueTimeout) {

    public InferenceLimits(int maxConcurrentInferences) {
        this(maxConcurrentInferences, 16, Duration.ofSeconds(1));
    }

    public InferenceLimits {
        if (maxConcurrentInferences < 1 || maxPendingInferences < 0) {
            throw new IllegalArgumentException("Expected positive concurrency and nonnegative queue capacity");
        }
        if (Objects.requireNonNull(queueTimeout, "queueTimeout").isNegative()) {
            throw new IllegalArgumentException("Queue timeout cannot be negative");
        }
    }
}

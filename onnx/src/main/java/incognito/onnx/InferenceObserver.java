package incognito.onnx;

@FunctionalInterface
public interface InferenceObserver {

    enum Outcome {
        SUCCESS, ERROR, QUEUE_FULL, TIMEOUT, INTERRUPTED, CLOSED
    }

    InferenceObserver NOOP = (outcome, waitNanos, executionNanos, detections) -> {};

    void record(Outcome outcome, long waitNanos, long executionNanos, int detections);
}

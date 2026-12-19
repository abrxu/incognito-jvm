package incognito.boot;

import java.util.function.IntSupplier;

import incognito.onnx.InferenceObserver;
import io.micrometer.core.instrument.MeterRegistry;

/** Keeps the starter's public observer API available to applications instrumenting models manually. */
public final class MicrometerInferenceObserver implements InferenceObserver {

    private final incognito.micrometer.MicrometerInferenceObserver delegate;

    public MicrometerInferenceObserver(MeterRegistry registry, String model) {
        delegate = new incognito.micrometer.MicrometerInferenceObserver(registry, model);
    }

    public void bindGauges(IntSupplier active, IntSupplier pending) {
        delegate.bindGauges(active, pending);
    }

    @Override
    public void record(Outcome outcome, long waitNanos, long executionNanos, int detections) {
        delegate.record(outcome, waitNanos, executionNanos, detections);
    }
}

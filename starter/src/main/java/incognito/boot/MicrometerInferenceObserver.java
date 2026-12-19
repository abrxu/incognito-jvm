package incognito.boot;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

import incognito.onnx.InferenceObserver;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;

public final class MicrometerInferenceObserver implements InferenceObserver {

    private record Meters(Counter attempts, Timer waiting, Timer execution) {}

    private final EnumMap<Outcome, Meters> meters = new EnumMap<>(Outcome.class);
    private final Counter detections;
    private volatile IntSupplier active = () -> 0;
    private volatile IntSupplier pending = () -> 0;

    public MicrometerInferenceObserver(MeterRegistry registry, String model) {
        if (!"pii-br".equals(model) && !"pii-distilbert-en".equals(model)) {
            throw new IllegalArgumentException("Expected pii-br or pii-distilbert-en");
        }
        var modelTag = Tags.of("model", model);
        detections = registry.counter("incognito.onnx.detections", modelTag);
        registry.gauge("incognito.onnx.active", modelTag, this, observer -> observer.active.getAsInt());
        registry.gauge("incognito.onnx.pending", modelTag, this, observer -> observer.pending.getAsInt());
        for (var outcome : Outcome.values()) {
            var tags = modelTag.and("outcome", outcome.name().toLowerCase(Locale.ROOT));
            var attempts = registry.counter("incognito.onnx.attempts", tags);
            var waiting = registry.timer("incognito.onnx.wait", tags);
            var execution = outcome == Outcome.SUCCESS || outcome == Outcome.ERROR
                    ? registry.timer("incognito.onnx.execution", tags) : null;
            meters.put(outcome, new Meters(attempts, waiting, execution));
        }
    }

    public void bindGauges(IntSupplier active, IntSupplier pending) {
        this.active = Objects.requireNonNull(active, "active");
        this.pending = Objects.requireNonNull(pending, "pending");
    }

    @Override
    public void record(Outcome outcome, long waitNanos, long executionNanos, int detections) {
        var sample = meters.get(outcome);
        sample.attempts().increment();
        sample.waiting().record(waitNanos, TimeUnit.NANOSECONDS);
        if (sample.execution() != null) {
            sample.execution().record(executionNanos, TimeUnit.NANOSECONDS);
        }
        if (outcome == Outcome.SUCCESS && detections > 0) {
            this.detections.increment(detections);
        }
    }
}

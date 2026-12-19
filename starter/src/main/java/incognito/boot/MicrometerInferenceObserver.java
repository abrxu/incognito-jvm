package incognito.boot;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

import incognito.onnx.InferenceObserver;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;

public final class MicrometerInferenceObserver implements InferenceObserver {

    private record Meters(Counter attempts, Timer waiting, Timer execution) {}

    private final EnumMap<Outcome, Meters> meters = new EnumMap<>(Outcome.class);
    private final Counter detections;
    private final List<Gauge> sessionGauges = new ArrayList<>(2);
    private volatile IntSupplier active = () -> 0;
    private volatile IntSupplier pending = () -> 0;

    public MicrometerInferenceObserver(MeterRegistry registry, String model) {
        if (!"pii-br".equals(model) && !"pii-distilbert-en".equals(model)) {
            throw new IllegalArgumentException("Expected pii-br or pii-distilbert-en");
        }
        var modelTag = Tags.of("model", model);
        detections = registry.counter("incognito.onnx.detections", modelTag);
        for (var outcome : Outcome.values()) {
            var tags = modelTag.and("outcome", outcome.name().toLowerCase(Locale.ROOT));
            var attempts = registry.counter("incognito.onnx.attempts", tags);
            var waiting = registry.timer("incognito.onnx.wait", tags);
            var execution = outcome == Outcome.SUCCESS || outcome == Outcome.ERROR
                    ? registry.timer("incognito.onnx.execution", tags) : null;
            meters.put(outcome, new Meters(attempts, waiting, execution));
        }

        var existing = registry.getMeters();
        var gauges = List.of(
                Gauge.builder("incognito.onnx.active", this, observer -> observer.active.getAsInt()),
                Gauge.builder("incognito.onnx.pending", this, observer -> observer.pending.getAsInt()));
        try {
            for (var builder : gauges) {
                var gauge = builder.tags(modelTag).register(registry);
                if (!existing.contains(gauge)) {
                    sessionGauges.add(gauge);
                }
            }
        }
        catch (RuntimeException | Error failure) {
            removeSessionGauges(registry);
            throw failure;
        }
    }

    void removeSessionGauges(MeterRegistry registry) {
        // Composite removal propagates by ID to children, including gauges they already owned.
        if (registry instanceof CompositeMeterRegistry) {
            return;
        }
        // A parent registry can outlive the detector. Keep cumulative meters and any host replacements.
        var registered = registry.getMeters();
        for (var gauge : sessionGauges) {
            if (registered.stream().anyMatch(current -> current == gauge)) {
                registry.remove(gauge);
            }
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

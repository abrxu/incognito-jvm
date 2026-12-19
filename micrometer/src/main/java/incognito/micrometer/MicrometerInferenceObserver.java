package incognito.micrometer;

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

/** Measures ONNX inference for one model in a registry. Bind the gauges after opening the model. */
public final class MicrometerInferenceObserver implements InferenceObserver, AutoCloseable {

    private record Meters(Counter attempts, Timer waiting, Timer execution) {}

    private final MeterRegistry registry;
    private final EnumMap<Outcome, Meters> meters = new EnumMap<>(Outcome.class);
    private final Counter detections;
    private final List<Gauge> sessionGauges = new ArrayList<>(2);
    private volatile IntSupplier active = () -> 0;
    private volatile IntSupplier pending = () -> 0;

    public MicrometerInferenceObserver(MeterRegistry registry, String model) {
        if (!"pii-br".equals(model) && !"pii-distilbert-en".equals(model)) {
            throw new IllegalArgumentException("Expected pii-br or pii-distilbert-en");
        }
        this.registry = registry;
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

        var gauges = List.of(
                Gauge.builder("incognito.onnx.active", this, observer -> observer.active.getAsInt()),
                Gauge.builder("incognito.onnx.pending", this, observer -> observer.pending.getAsInt()));
        try {
            for (var builder : gauges) {
                // Registry listeners can install the other gauge while registering the first one.
                var existing = registry.getMeters();
                var gauge = builder.tags(modelTag).register(registry);
                if (existing.stream().noneMatch(current -> current == gauge)) {
                    sessionGauges.add(gauge);
                }
            }
        }
        catch (RuntimeException | Error failure) {
            removeSessionGauges(failure);
            throw failure;
        }
    }

    /** Removes session-owned gauges where safe. Cumulative counters and timers stay registered. */
    @Override
    public void close() {
        removeSessionGauges(null);
    }

    private void removeSessionGauges(Throwable registrationFailure) {
        // Composite removal propagates by ID to children, including gauges they already owned.
        if (registry instanceof CompositeMeterRegistry) {
            return;
        }
        Throwable failure = registrationFailure;
        for (var gauge : sessionGauges) {
            try {
                // remove() uses the ID. Check identity again after each host callback.
                if (registry.getMeters().stream().anyMatch(current -> current == gauge)) {
                    registry.remove(gauge);
                }
            }
            catch (RuntimeException | Error removalFailure) {
                if (failure == null) {
                    failure = removalFailure;
                }
                else if (failure != removalFailure) {
                    failure.addSuppressed(removalFailure);
                }
            }
        }
        if (registrationFailure == null && failure instanceof RuntimeException exception) {
            throw exception;
        }
        if (registrationFailure == null && failure instanceof Error error) {
            throw error;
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

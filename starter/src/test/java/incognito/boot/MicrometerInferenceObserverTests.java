package incognito.boot;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.onnx.InferenceObserver.Outcome;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MicrometerInferenceObserverTests {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @AfterEach
    void closeRegistry() {
        registry.close();
    }

    @Test
    void measuresWaitingForEveryAttemptAndExecutionOnlyForAdmittedRequests() {
        var observer = new MicrometerInferenceObserver(registry, "pii-distilbert-en");
        for (var outcome : Outcome.values()) {
            observer.record(outcome, 15, 80, 3);
            var tag = outcome.name().toLowerCase(Locale.ROOT);
            assertThat(registry.get("incognito.onnx.attempts").tag("outcome", tag).counter().count()).isEqualTo(1);
            var waiting = registry.get("incognito.onnx.wait").tag("outcome", tag).timer();
            assertThat(waiting.totalTime(TimeUnit.NANOSECONDS)).isEqualTo(15);
            var execution = registry.find("incognito.onnx.execution").tag("outcome", tag).timer();
            if (outcome == Outcome.SUCCESS || outcome == Outcome.ERROR) {
                assertThat(execution.totalTime(TimeUnit.NANOSECONDS)).isEqualTo(80);
            }
            else {
                assertThat(execution).isNull();
            }
        }
        assertThat(registry.get("incognito.onnx.detections").counter().count()).isEqualTo(3);
        assertThat(registry.getMeters()).allSatisfy(meter -> {
            assertThat(meter.getId().getTag("model")).isEqualTo("pii-distilbert-en");
            assertThat(meter.getId().getTags()).extracting(Tag::getKey).isSubsetOf("model", "outcome");
        });
    }

    @Test
    void readsCurrentCountsAndKeepsModelsSeparate() {
        var portuguese = new MicrometerInferenceObserver(registry, "pii-br");
        var english = new MicrometerInferenceObserver(registry, "pii-distilbert-en");
        var active = new AtomicInteger(2);
        var pending = new AtomicInteger(5);
        portuguese.bindGauges(active::get, pending::get);
        english.bindGauges(() -> 1, () -> 3);
        assertThat(registry.get("incognito.onnx.active").tag("model", "pii-br").gauge().value()).isEqualTo(2);
        assertThat(registry.get("incognito.onnx.pending").tag("model", "pii-br").gauge().value()).isEqualTo(5);
        pending.set(0);
        assertThat(registry.get("incognito.onnx.pending").tag("model", "pii-br").gauge().value()).isZero();
        assertThat(registry.get("incognito.onnx.pending").tag("model", "pii-distilbert-en").gauge().value()).isEqualTo(3);
    }

    @Test
    void cleanupPreservesExistingAndReplacedHostGauges() {
        var active = Gauge.builder("incognito.onnx.active", () -> 2).tag("model", "pii-br").register(registry);
        var observer = new MicrometerInferenceObserver(registry, "pii-br");
        registry.remove(registry.get("incognito.onnx.pending").gauge());
        var pending = Gauge.builder("incognito.onnx.pending", () -> 3).tag("model", "pii-br").register(registry);

        observer.removeSessionGauges(registry);

        assertThat(registry.get("incognito.onnx.active").gauge()).isSameAs(active);
        assertThat(registry.get("incognito.onnx.pending").gauge()).isSameAs(pending);
    }

    @Test
    void cleanupPreservesAGaugeAddedByTheHostDuringRegistration() {
        registry.config().onMeterAdded(meter -> {
            if (meter.getId().getName().equals("incognito.onnx.active")) {
                Gauge.builder("incognito.onnx.pending", () -> 3).tag("model", "pii-br").register(registry);
            }
        });
        var observer = new MicrometerInferenceObserver(registry, "pii-br");

        observer.removeSessionGauges(registry);

        assertThat(registry.get("incognito.onnx.pending").gauge().value()).isEqualTo(3);
    }

    @Test
    void cleanupPreservesAGaugeReplacedByTheHostDuringRemoval() {
        var observer = new MicrometerInferenceObserver(registry, "pii-br");
        registry.config().onMeterRemoved(meter -> {
            if (meter.getId().getName().equals("incognito.onnx.active")) {
                registry.remove(registry.get("incognito.onnx.pending").gauge());
                Gauge.builder("incognito.onnx.pending", () -> 3).tag("model", "pii-br").register(registry);
            }
        });

        observer.removeSessionGauges(registry);

        assertThat(registry.get("incognito.onnx.pending").gauge().value()).isEqualTo(3);
    }

    @Test
    void cleanupAttemptsBothGaugesWhenARemovalListenerFails() {
        var observer = new MicrometerInferenceObserver(registry, "pii-br");
        registry.config().onMeterRemoved(meter -> {
            if (meter.getId().getName().equals("incognito.onnx.active")) {
                throw new IllegalStateException("removal failed");
            }
        });

        assertThatThrownBy(() -> observer.removeSessionGauges(registry))
                .isInstanceOf(IllegalStateException.class).hasMessage("removal failed");
        assertThat(registry.find("incognito.onnx.active").gauge()).isNull();
        assertThat(registry.find("incognito.onnx.pending").gauge()).isNull();
    }

    @Test
    void failedRollbackDoesNotMaskTheRegistrationFailure() {
        registry.counter("incognito.onnx.pending", "model", "pii-br");
        var listenerFailure = new IllegalStateException("removal failed");
        registry.config().onMeterRemoved(meter -> { throw listenerFailure; });

        assertThatThrownBy(() -> new MicrometerInferenceObserver(registry, "pii-br"))
                .isInstanceOf(IllegalArgumentException.class).hasSuppressedException(listenerFailure);
    }

    @Test
    void cleanupCannotRemoveAGaugeOwnedByAChildRegistry() {
        var active = Gauge.builder("incognito.onnx.active", () -> 2).tag("model", "pii-br").register(registry);
        var composite = new CompositeMeterRegistry();
        try {
            composite.add(registry);
            var observer = new MicrometerInferenceObserver(composite, "pii-br");
            observer.removeSessionGauges(composite);
            assertThat(registry.get("incognito.onnx.active").gauge()).isSameAs(active);
        }
        finally {
            composite.close();
        }
    }

    @Test
    void failedPendingGaugeRegistrationReleasesTheActiveGauge() {
        var conflict = registry.counter("incognito.onnx.pending", "model", "pii-br");
        assertThatThrownBy(() -> new MicrometerInferenceObserver(registry, "pii-br"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(registry.find("incognito.onnx.active").gauge()).isNull();
        assertThat(registry.get("incognito.onnx.pending").counter()).isSameAs(conflict);
    }

    @Test
    void refusesUnboundedModelTagsBeforeRegistration() {
        assertThatThrownBy(() -> new MicrometerInferenceObserver(registry, "custom"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(registry.getMeters()).isEmpty();
    }
}

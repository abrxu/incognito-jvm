package incognito.micrometer;

import io.micrometer.core.instrument.Gauge;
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
    void cleanupPreservesExistingAndReplacedHostGauges() {
        var active = Gauge.builder("incognito.onnx.active", () -> 2).tag("model", "pii-br").register(registry);
        var observer = new MicrometerInferenceObserver(registry, "pii-br");
        registry.remove(registry.get("incognito.onnx.pending").gauge());
        var pending = Gauge.builder("incognito.onnx.pending", () -> 3).tag("model", "pii-br").register(registry);

        observer.close();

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

        observer.close();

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

        observer.close();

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

        assertThatThrownBy(observer::close)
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
            observer.close();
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
}

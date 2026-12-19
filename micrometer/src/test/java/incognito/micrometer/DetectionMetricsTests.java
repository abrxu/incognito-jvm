package incognito.micrometer;

import java.util.List;
import java.util.concurrent.TimeUnit;

import incognito.DetectionProfile;
import incognito.Detector;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.distribution.pause.PauseDetector;
import io.micrometer.core.instrument.noop.NoopTimer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DetectionMetricsTests {

    @Test
    void sharesMetersByProfileAcrossDetectors() {
        var registry = new SimpleMeterRegistry();
        try {
            var first = DetectionMetrics.instrument(Detector.baseline(), DetectionProfile.PERFORMANCE, registry);
            var second = DetectionMetrics.instrument(Detector.baseline(), DetectionProfile.PERFORMANCE, registry);
            first.detect("demo@example.org");
            second.detect("demo@example.org and user@example.org");
            second.detect("No matches");

            assertThat(registry.getMeters()).hasSize(4);
            assertThat(registry.get("incognito.detection").tag("outcome", "matched").timer().count()).isEqualTo(2);
            assertThat(registry.get("incognito.detection").tag("outcome", "empty").timer().count()).isOne();
            assertThat(registry.get("incognito.detection.spans").tag("profile", "performance").counter().count())
                    .isEqualTo(3);
        }
        finally {
            registry.close();
        }
    }

    @Test
    void timerFailurePreservesBothResultsAndDetectorFailures() {
        var registry = new SimpleMeterRegistry() {
            @Override
            protected Timer newTimer(Meter.Id id, DistributionStatisticConfig config, PauseDetector detector) {
                return new NoopTimer(id) {
                    @Override
                    public void record(long amount, TimeUnit unit) {
                        throw new IllegalStateException("timer unavailable");
                    }
                };
            }
        };
        try {
            var hits = List.of(new Detector.Hit("BADGE", 0, 5));
            var failure = new IllegalArgumentException("detection failed");
            var detector = DetectionMetrics.instrument(text -> {
                if (text.isEmpty()) {
                    throw failure;
                }
                return hits;
            }, DetectionProfile.STRICT, registry);

            assertThat(detector.detect("ID123")).isSameAs(hits);
            assertThatThrownBy(() -> detector.detect("")).isSameAs(failure);
        }
        finally {
            registry.close();
        }
    }
}

package incognito.micrometer;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import incognito.DetectionProfile;
import incognito.Detector;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;

public final class DetectionMetrics {

    private DetectionMetrics() {}

    /** Instruments the composed detector so only final spans count towards the total. */
    public static Detector instrument(Detector detector, DetectionProfile profile, MeterRegistry registry) {
        Objects.requireNonNull(detector, "detector");
        var tags = Tags.of("profile", profile.name().toLowerCase(Locale.ROOT));
        var matched = registry.timer("incognito.detection", tags.and("outcome", "matched"));
        var empty = registry.timer("incognito.detection", tags.and("outcome", "empty"));
        var error = registry.timer("incognito.detection", tags.and("outcome", "error"));
        var spans = registry.counter("incognito.detection.spans", tags);
        return text -> {
            long start = System.nanoTime();
            var outcome = error;
            int count = 0;
            try {
                var hits = detector.detect(text);
                count = hits.size();
                outcome = count == 0 ? empty : matched;
                return hits;
            }
            finally {
                record(outcome, start, spans, count);
            }
        };
    }

    private static void record(Timer outcome, long start, Counter spans, int count) {
        try {
            outcome.record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            if (count > 0) {
                spans.increment(count);
            }
        }
        catch (RuntimeException ignored) {
            // A failing registry must not change the result or mask a detection failure.
        }
    }
}

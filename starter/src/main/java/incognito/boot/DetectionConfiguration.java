package incognito.boot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import incognito.DetectionProfile;
import incognito.Detector;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@Import(DetectionConfiguration.Metrics.class)
@EnableConfigurationProperties(DetectionConfiguration.Settings.class)
class DetectionConfiguration {

    @ConfigurationProperties("spring.incognito")
    record Settings(@DefaultValue("BALANCED") DetectionProfile profile, List<Rule> rules) {
        Settings {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    record Rule(String type, String pattern) {
        Detector compile(int index) {
            String key = "spring.incognito.rules[" + index + "]";
            if (type == null || !type.matches("[A-Z][A-Z0-9_]{0,47}")) {
                throw new IllegalArgumentException(key + ".type must match [A-Z][A-Z0-9_]{0,47}");
            }
            if (pattern == null || pattern.isBlank()) {
                throw new IllegalArgumentException(key + ".pattern must be nonblank");
            }
            try {
                var compiled = Pattern.compile(pattern);
                if (compiled.matcher("").find()) {
                    throw new IllegalArgumentException(key + ".pattern must not match empty input");
                }
                return Detector.pattern(type, compiled);
            }
            catch (PatternSyntaxException failure) {
                throw new IllegalArgumentException(key + ".pattern must be a valid Java regular expression");
            }
        }
    }

    // Keep the composed policy distinct from the local Detector supplied by the host or ONNX.
    record ProfileDetector(Detector detector) {}

    interface Monitoring {
        Detector wrap(Detector detector);
    }

    @ConditionalOnClass(MeterRegistry.class)
    @ConditionalOnProperty(prefix = "spring.incognito.metrics", name = "enabled", havingValue = "true")
    static class Metrics {

        @Bean
        Monitoring incognitoDetectionMonitoring(Settings settings, ObjectProvider<MeterRegistry> registries) {
            var registry = MeterRegistries.select(registries);
            if (registry == null) {
                return detector -> detector;
            }
            var tags = Tags.of("profile", settings.profile().name().toLowerCase(Locale.ROOT));
            var matched = registry.timer("incognito.detection", tags.and("outcome", "matched"));
            var empty = registry.timer("incognito.detection", tags.and("outcome", "empty"));
            var error = registry.timer("incognito.detection", tags.and("outcome", "error"));
            var spans = registry.counter("incognito.detection.spans", tags);
            return detector -> text -> {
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

    @Bean
    ProfileDetector incognitoProfileDetector(Settings settings, ObjectProvider<Detector> detectors,
            ObjectProvider<DetectionRule> rules, ListableBeanFactory factory) {
        var profile = settings.profile();
        var local = profile == DetectionProfile.PERFORMANCE ? null : detectors.getIfAvailable(() -> {
            throw new IllegalStateException("spring.incognito.profile=" + profile.name().toLowerCase(Locale.ROOT)
                    + " requires an incognito.Detector bean. Provide one or configure a local ONNX model.");
        });
        var sources = new ArrayList<Detector>();
        sources.add(profile.detector(local));
        for (int i = 0; i < settings.rules().size(); i++) {
            sources.add(settings.rules().get(i).compile(i));
        }
        rules.orderedStream().map(DetectionRule::detector).forEachOrdered(sources::add);
        var detector = sources.size() == 1 ? sources.getFirst() : Detector.combine(sources.toArray(Detector[]::new));
        // A child may share the registry, but must opt in to monitoring its own detector.
        var localMetrics = factory.getBeansOfType(Monitoring.class, false, false).values();
        return new ProfileDetector(localMetrics.stream().findFirst().map(m -> m.wrap(detector)).orElse(detector));
    }
}

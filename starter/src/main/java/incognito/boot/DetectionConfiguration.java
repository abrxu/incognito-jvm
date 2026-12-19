package incognito.boot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import incognito.DetectionProfile;
import incognito.Detector;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;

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

    @Bean
    ProfileDetector incognitoProfileDetector(Settings settings, ObjectProvider<Detector> detectors,
            ObjectProvider<DetectionRule> rules) {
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
        return new ProfileDetector(detector);
    }
}

package incognito.boot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.ModelProvider;
import incognito.micrometer.DetectionMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

@Import({DetectionConfiguration.Metrics.class, DetectionConfiguration.Policy.class})
class DetectionConfiguration {

    @ConfigurationProperties("incognito")
    record Settings(@DefaultValue("BALANCED") DetectionProfile profile, @DefaultValue Spanish spanish,
            List<Rule> rules, Model model) {
        Settings {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    record Spanish(@DefaultValue("false") boolean enabled) {}

    // Resolve and validate the same policy before a model can be opened by either consumer.
    @EnableConfigurationProperties(Settings.class)
    static final class Policy {
        private final Environment environment;
        final Settings settings;
        final List<Detector> rules;

        Policy(Settings settings, Environment environment) {
            this.settings = settings;
            this.environment = environment;
            if (settings.model() != null) {
                checkPlaceholders("model.provider");
                checkPlaceholders("model.name");
            }
            if ("true".equalsIgnoreCase(environment.getProperty("incognito.advisor.enabled"))) {
                requireResolved("advisor.trusted-system-prompt");
            }
            var configured = new ArrayList<Detector>();
            if (settings.spanish().enabled()) {
                configured.add(Detector.spanish());
            }
            for (int i = 0; i < settings.rules().size(); i++) {
                requireResolved("rules[" + i + "].pattern");
                configured.add(settings.rules().get(i).compile(i));
            }
            this.rules = List.copyOf(configured);
        }

        private void requireResolved(String key) {
            try {
                checkPlaceholders(key);
            }
            catch (IllegalArgumentException unresolved) {
                // The cause can include the original pattern or prompt.
                throw new IllegalStateException("Resolve placeholders in incognito." + key);
            }
        }

        void checkPlaceholders(String key) {
            // The binder can retain unresolved placeholders. Resolve from the original
            // key, even if the host allows unresolved nested placeholders elsewhere.
            var name = "incognito." + key;
            if (environment.containsProperty(name)) {
                environment.resolveRequiredPlaceholders("${" + name + "}");
            }
        }
    }

    record Model(String provider, String name) {}

    record Rule(String type, String pattern) {
        Detector compile(int index) {
            return Detector.configuredPattern(type, pattern, "incognito.rules[" + index + "]");
        }
    }

    // Keep the composed policy distinct from the local Detector supplied by the host or ONNX.
    record ProfileDetector(Detector detector) implements DetectionPolicy {}

    interface Monitoring {
        Detector wrap(Detector detector);
    }

    @ConditionalOnClass(MeterRegistry.class)
    @ConditionalOnProperty(prefix = "incognito.metrics", name = "enabled", havingValue = "true")
    static class Metrics {

        @Bean
        Monitoring incognitoDetectionMonitoring(Settings settings, ObjectProvider<MeterRegistry> registries) {
            var registry = MeterRegistries.select(registries);
            if (registry == null) {
                return detector -> detector;
            }
            return detector -> DetectionMetrics.instrument(detector, settings.profile(), registry);
        }
    }

    @Bean
    ProfileDetector incognitoProfileDetector(Policy policy, ObjectProvider<Detector> detectors,
            ObjectProvider<ModelProvider> providers, ObjectProvider<DetectionRule> rules, ListableBeanFactory factory) {
        var sources = new ArrayList<Detector>();
        sources.add(policy.settings.profile().detector(localDetector(policy.settings, detectors, providers, factory)));
        sources.addAll(policy.rules);
        rules.orderedStream().map(DetectionRule::detector).forEachOrdered(sources::add);
        var detector = sources.size() == 1 ? sources.getFirst() : Detector.combine(sources.toArray(Detector[]::new));
        // A child may share the registry, but must opt in to monitoring its own detector.
        var localMetrics = factory.getBeansOfType(Monitoring.class, false, false).values();
        return new ProfileDetector(localMetrics.stream().findFirst().map(m -> m.wrap(detector)).orElse(detector));
    }

    private static Detector localDetector(Settings settings, ObjectProvider<Detector> detectors,
            ObjectProvider<ModelProvider> providers, ListableBeanFactory factory) {
        var model = settings.model();
        if (model != null) {
            if (settings.profile() == DetectionProfile.PERFORMANCE) {
                throw new IllegalStateException("incognito.model.provider requires incognito.profile=balanced or strict");
            }
            if (BeanFactoryUtils.beanNamesForTypeIncludingAncestors(factory, Detector.class, true, false).length != 0) {
                throw new IllegalStateException("incognito.model.provider conflicts with an incognito.Detector bean");
            }
            return ModelProvider.select(providers, model.provider(), model.name());
        }
        if (settings.profile() == DetectionProfile.PERFORMANCE) {
            return null;
        }
        return detectors.getIfAvailable(() -> {
            throw new IllegalStateException("incognito.profile=" + settings.profile().name().toLowerCase(Locale.ROOT)
                    + " requires an incognito.Detector bean. Provide one, select a model provider or enable local ONNX.");
        });
    }
}

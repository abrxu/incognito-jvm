package incognito.quarkus;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.ModelProvider;
import io.quarkus.arc.All;
import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.config.SmallRyeConfig;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

@Singleton
public class IncognitoProducer {
    private final MetricsSupport metrics = new MetricsSupport();
    private OnnxSupport.Session session;

    // Tie @Dependent providers to this singleton so CDI destroys them even if pseudonymizer creation fails.
    @Inject
    @Any
    Instance<ModelProvider> providers;

    void initialize(@Observes StartupEvent event, InjectableInstance<Pseudonymizer> beans) {
        // Validate the extension eagerly without invoking an application producer before its first use.
        var selected = beans.getHandle();
        if (selected.getBean().isDefaultBean()) {
            selected.get();
        }
    }

    @Produces
    @Singleton
    @DefaultBean
    Pseudonymizer pseudonymizer(IncognitoConfig config, SmallRyeConfig properties,
            @Default Instance<Detector> detectors, @All List<DetectionRule> rules) {
        validateSwitchNames(properties);
        var sources = new ArrayList<Detector>();
        if (config.spanish().enabled()) {
            sources.add(Detector.spanish());
        }
        for (int i = 0; i < config.rules().size(); i++) {
            var rule = config.rules().get(i);
            sources.add(Detector.configuredPattern(rule.type(), rule.pattern(), "quarkus.incognito.rules[" + i + "]"));
        }
        for (var rule : rules) {
            sources.add(Objects.requireNonNull(rule.detector(), "DetectionRule must supply a detector"));
        }

        try {
            var profile = config.profile();
            sources.addFirst(profile.detector(localDetector(config, detectors)));
            var combined = sources.size() == 1 ? sources.getFirst() : Detector.combine(sources.toArray(Detector[]::new));
            var detector = config.metrics().enabled() ? metrics.instrument(combined, profile) : combined;
            return (scope, text) -> scope.detectAndProtect(text, detector);
        }
        catch (RuntimeException | Error failure) {
            var opened = session;
            session = null;
            try (metrics; opened) {
                throw failure;
            }
        }
    }

    static void validateSwitchNames(SmallRyeConfig properties) {
        // Look up only these keys so active profiles and environment variables follow Quarkus resolution.
        for (var key : List.of("quarkus.incognito.spanish.enabled", "quarkus.incognito.metrics.enabled",
                "quarkus.incognito.onnx.enabled", "quarkus.incognito.onnx.metrics-enabled")) {
            var typo = key.replace("enabled", "enable");
            if (properties.isPropertyPresent(typo)) {
                throw new ConfigurationException("Unknown switch " + typo + ". Use " + key + " instead.");
            }
        }
    }

    private Detector localDetector(IncognitoConfig config, Instance<Detector> detectors) {
        if (config.model().isPresent()) {
            if (config.profile() == DetectionProfile.PERFORMANCE) {
                throw new IllegalStateException("quarkus.incognito.model.provider requires "
                        + "quarkus.incognito.profile=balanced or strict");
            }
            if (config.onnx().enabled() || !detectors.isUnsatisfied()) {
                throw new IllegalStateException("quarkus.incognito.model.provider cannot be combined with "
                        + "quarkus.incognito.onnx.enabled=true or an @Default incognito.Detector bean");
            }
            var model = config.model().orElseThrow();
            return ModelProvider.select(providers, model.provider(), model.name());
        }
        if (config.profile() == DetectionProfile.PERFORMANCE) {
            if (config.onnx().enabled()) {
                throw new IllegalStateException("quarkus.incognito.onnx.enabled=true requires "
                        + "quarkus.incognito.profile=balanced or strict");
            }
            return null;
        }
        if (detectors.isAmbiguous()) {
            throw new IllegalStateException("Multiple @Default incognito.Detector beans found. Provide exactly one.");
        }
        if (config.onnx().enabled()) {
            if (!detectors.isUnsatisfied()) {
                throw new IllegalStateException("quarkus.incognito.onnx.enabled=true conflicts with "
                        + "the application's @Default incognito.Detector bean");
            }
            session = OnnxSupport.open(config.onnx(), metrics);
            return session.detector();
        }
        if (detectors.isUnsatisfied()) {
            throw new IllegalStateException("quarkus.incognito.profile=" + config.profile().name().toLowerCase(Locale.ROOT)
                    + " requires an incognito.Detector bean. Provide one, select a model provider or enable local ONNX.");
        }
        return detectors.get();
    }

    @PreDestroy
    void close() {
        try (metrics; var opened = session) {
            session = null;
        }
    }
}

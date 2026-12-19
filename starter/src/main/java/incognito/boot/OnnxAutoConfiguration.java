package incognito.boot;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.micrometer.MicrometerInferenceObserver;
import incognito.onnx.EnglishDetector;
import incognito.onnx.InferenceLimits;
import incognito.onnx.InferenceObserver;
import incognito.onnx.PtBrDetector;
import incognito.setup.ModelSetup;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "enabled", havingValue = "true")
@ConditionalOnMissingBean(Detector.class)
@EnableConfigurationProperties(OnnxAutoConfiguration.Settings.class)
@Import(DetectionConfiguration.Policy.class)
public class OnnxAutoConfiguration {

    @ConfigurationProperties("spring.incognito.onnx")
    public record Settings(Path directory, @DefaultValue("pii-br") String model,
            @DefaultValue("1") int maxConcurrentInferences,
            @DefaultValue("16") int maxPendingInferences,
            @DefaultValue("1s") Duration queueTimeout,
            @DefaultValue("false") boolean metricsEnabled,
            @DefaultValue("2") int intraOpThreads,
            @DefaultValue("offline") String downloadMode) {
        @ConstructorBinding
        public Settings {
            if (!"pii-br".equals(model) && !"pii-distilbert-en".equals(model)) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.model to pii-br or pii-distilbert-en");
            }
            if (!"offline".equals(downloadMode) && !"auto".equals(downloadMode)) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.download-mode to offline or auto");
            }
            if (maxConcurrentInferences < 1) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.max-concurrent-inferences to a positive integer");
            }
            if (maxPendingInferences < 0) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.max-pending-inferences to a nonnegative integer");
            }
            if (queueTimeout == null || queueTimeout.isNegative()) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.queue-timeout to a nonnegative duration");
            }
            if (intraOpThreads < 1) {
                throw new IllegalArgumentException("Set spring.incognito.onnx.intra-op-threads to a positive integer");
            }
        }

        public Settings(Path directory, String model, int maxConcurrentInferences, int maxPendingInferences,
                Duration queueTimeout, boolean metricsEnabled, int intraOpThreads) {
            this(directory, model, maxConcurrentInferences, maxPendingInferences, queueTimeout, metricsEnabled,
                    intraOpThreads, "offline");
        }

        public Settings(Path directory, String model, int maxConcurrentInferences,
                int maxPendingInferences, Duration queueTimeout, boolean metricsEnabled) {
            this(directory, model, maxConcurrentInferences, maxPendingInferences, queueTimeout, metricsEnabled, 2);
        }

        public Settings(Path directory, String model, int maxConcurrentInferences) {
            this(directory, model, maxConcurrentInferences, 16, Duration.ofSeconds(1), false);
        }

        public Settings(Path directory, String model) {
            this(directory, model, 1);
        }

        public Settings(Path directory) {
            this(directory, "pii-br");
        }

        Path resolveDirectory(DetectionConfiguration.Policy policy) {
            if (policy.settings.model() != null) {
                throw new IllegalStateException("spring.incognito.model.provider conflicts with spring.incognito.onnx.enabled=true");
            }
            if (downloadMode.equals("auto") && policy.settings.profile() == DetectionProfile.PERFORMANCE) {
                throw new IllegalStateException("spring.incognito.onnx.download-mode=auto requires "
                        + "spring.incognito.profile=balanced or strict");
            }
            policy.checkPlaceholders("onnx.directory");
            try {
                return ModelSetup.resolve(model, directory, downloadMode);
            }
            catch (UncheckedIOException failure) {
                throw new IllegalStateException("Could not provision " + model + ". Check spring.incognito.onnx.directory "
                        + "and spring.incognito.onnx.download-mode.", failure);
            }
        }
    }

    private record Monitoring(InferenceObserver observer, BiConsumer<IntSupplier, IntSupplier> gauges,
            Runnable cleanup) implements AutoCloseable {

        static Monitoring none() {
            return new Monitoring(InferenceObserver.NOOP, (active, pending) -> {}, () -> {});
        }

        @Override
        public void close() {
            cleanup.run();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({MeterRegistry.class, InferenceObserver.class})
    @ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "metrics-enabled", havingValue = "true")
    static class Metrics {

        @Bean
        Monitoring incognitoOnnxMonitoring(Settings settings, ObjectProvider<MeterRegistry> registries) {
            var registry = MeterRegistries.select(registries);
            if (registry == null) {
                return Monitoring.none();
            }
            var metrics = new MicrometerInferenceObserver(registry, settings.model());
            return new Monitoring(metrics, metrics::bindGauges, metrics::close);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(PtBrDetector.class)
    @ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "model", havingValue = "pii-br", matchIfMissing = true)
    static class LocalPtBrDetector {

        @Bean(destroyMethod = "close")
        PtBrDetector ptBrDetector(Settings settings, DetectionConfiguration.Policy policy,
                ObjectProvider<Monitoring> monitoring) {
            var metrics = monitoring.getIfAvailable(Monitoring::none);
            var limits = new InferenceLimits(settings.maxConcurrentInferences(), settings.maxPendingInferences(),
                    settings.queueTimeout(), settings.intraOpThreads());
            var detector = new PtBrDetector(settings.resolveDirectory(policy), limits, metrics.observer());
            metrics.gauges().accept(detector::activeInferences, detector::pendingInferences);
            return detector;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(EnglishDetector.class)
    @ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "model", havingValue = "pii-distilbert-en")
    static class LocalEnglishDetector {

        @Bean(destroyMethod = "close")
        EnglishDetector englishDetector(Settings settings, DetectionConfiguration.Policy policy,
                ObjectProvider<Monitoring> monitoring) {
            var metrics = monitoring.getIfAvailable(Monitoring::none);
            var limits = new InferenceLimits(settings.maxConcurrentInferences(), settings.maxPendingInferences(),
                    settings.queueTimeout(), settings.intraOpThreads());
            var detector = new EnglishDetector(settings.resolveDirectory(policy), limits, metrics.observer());
            metrics.gauges().accept(detector::activeInferences, detector::pendingInferences);
            return detector;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingClass("incognito.onnx.PtBrDetector")
    @ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "model", havingValue = "pii-br", matchIfMissing = true)
    static class MissingPtBrModule {

        @Bean
        Detector missingDetector() {
            throw new IllegalStateException("Add incognito-onnx before enabling spring.incognito.onnx");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingClass("incognito.onnx.EnglishDetector")
    @ConditionalOnProperty(prefix = "spring.incognito.onnx", name = "model", havingValue = "pii-distilbert-en")
    static class MissingEnglishModule {

        @Bean
        Detector missingDetector() {
            throw new IllegalStateException("Add incognito-onnx before enabling spring.incognito.onnx");
        }
    }
}

package incognito.quarkus;

import java.io.UncheckedIOException;
import java.nio.file.Path;

import incognito.Detector;
import incognito.micrometer.MicrometerInferenceObserver;
import incognito.onnx.EnglishDetector;
import incognito.onnx.InferenceLimits;
import incognito.onnx.InferenceObserver;
import incognito.onnx.PtBrDetector;
import incognito.setup.ModelSetup;

final class OnnxSupport {

    private OnnxSupport() {}

    static Session open(IncognitoConfig.Onnx config, MetricsSupport monitoring) {
        if (!"pii-br".equals(config.model()) && !"pii-distilbert-en".equals(config.model())) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.model to pii-br or pii-distilbert-en");
        }
        if (!"auto".equals(config.downloadMode()) && !"offline".equals(config.downloadMode())) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.download-mode to auto or offline");
        }
        if (config.maxConcurrentInferences() < 1) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.max-concurrent-inferences to a positive integer");
        }
        if (config.maxPendingInferences() < 0) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.max-pending-inferences to a nonnegative integer");
        }
        if (config.queueTimeout().isNegative()) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.queue-timeout to a nonnegative duration");
        }
        if (config.intraOpThreads() < 1) {
            throw new IllegalArgumentException("Set quarkus.incognito.onnx.intra-op-threads to a positive integer");
        }
        try {
            Class.forName("incognito.onnx.InferenceLimits", false, OnnxSupport.class.getClassLoader());
        }
        catch (ClassNotFoundException missingOnnx) {
            throw new IllegalStateException("Add incognito-onnx before enabling quarkus.incognito.onnx");
        }
        return LocalModel.open(config, monitoring);
    }

    private interface Cleanup extends AutoCloseable {
        @Override
        void close();
    }

    record Session(Detector detector, Cleanup model, Cleanup gauges) implements AutoCloseable {
        @Override
        public void close() {
            try (gauges) {
                model.close();
            }
        }
    }

    // Keep the optional ONNX types out of the class verified before the module check.
    private static final class LocalModel {
        static Session open(IncognitoConfig.Onnx config, MetricsSupport monitoring) {
            var limits = new InferenceLimits(config.maxConcurrentInferences(), config.maxPendingInferences(),
                    config.queueTimeout(), config.intraOpThreads());
            Path directory;
            try {
                directory = ModelSetup.resolve(config.model(), config.directory().orElse(null), config.downloadMode());
            }
            catch (IllegalArgumentException | UncheckedIOException failure) {
                throw new IllegalStateException("Cannot prepare " + config.model()
                        + ". Check quarkus.incognito.onnx.directory and quarkus.incognito.onnx.download-mode", failure);
            }
            var registry = config.metricsEnabled() ? monitoring.inferenceRegistry() : null;
            var metrics = registry == null ? null : new MicrometerInferenceObserver(registry, config.model());
            var observer = metrics == null ? InferenceObserver.NOOP : metrics;
            Cleanup model = null;
            try {
                Detector detector;
                if ("pii-br".equals(config.model())) {
                    var portuguese = new PtBrDetector(directory, limits, observer);
                    detector = portuguese;
                    model = portuguese::close;
                    if (metrics != null) {
                        metrics.bindGauges(portuguese::activeInferences, portuguese::pendingInferences);
                    }
                }
                else {
                    var english = new EnglishDetector(directory, limits, observer);
                    detector = english;
                    model = english::close;
                    if (metrics != null) {
                        metrics.bindGauges(english::activeInferences, english::pendingInferences);
                    }
                }
                return new Session(detector, model, metrics == null ? null : metrics::close);
            }
            catch (RuntimeException | Error failure) {
                try (metrics; var opened = model) {
                    throw failure;
                }
            }
        }
    }
}

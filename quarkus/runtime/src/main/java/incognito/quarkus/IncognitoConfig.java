package incognito.quarkus;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import incognito.DetectionProfile;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithConverter;
import io.smallrye.config.WithDefault;
import org.eclipse.microprofile.config.spi.Converter;

/** Local detection settings for the default pseudonymizer. */
@ConfigMapping(prefix = "quarkus.incognito")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface IncognitoConfig {

    /** Detection profile. Balanced and strict require a CDI detector or a local ONNX model. */
    @WithDefault("performance")
    DetectionProfile profile();

    /** Additional regular expressions applied in every profile. */
    List<Rule> rules();

    /** Local ONNX inference settings. */
    Onnx onnx();

    /** Detection metrics settings. */
    Metrics metrics();

    interface Rule {
        /** Token type, starting with an uppercase letter and using up to 48 uppercase letters, digits or underscores. */
        String type();

        /** Java regular expression matching the whole span to protect. It must not match empty input. */
        String pattern();
    }

    interface Onnx {
        /** Load a local model at startup for the balanced or strict profile. */
        @WithDefault("false")
        @WithConverter(StrictBoolean.class)
        boolean enabled();

        /** Local model identifier, either {@code pii-br} or {@code pii-distilbert-en}. */
        @WithDefault("pii-br")
        String model();

        /** Directory containing the model files. Required when ONNX is enabled. */
        Optional<Path> directory();

        /** Number of threads available to execute a single ONNX operator. */
        @WithDefault("2")
        int intraOpThreads();

        /** Maximum number of inferences running at once. */
        @WithDefault("1")
        int maxConcurrentInferences();

        /** Maximum number of inferences waiting for a slot. Zero disables queuing. */
        @WithDefault("16")
        int maxPendingInferences();

        /** Maximum time to wait for an inference slot. */
        @WithDefault("1s")
        Duration queueTimeout();

        /** Record local model inference and queue metrics. */
        @WithDefault("false")
        @WithConverter(StrictBoolean.class)
        boolean metricsEnabled();
    }

    interface Metrics {
        /** Record detection duration, outcomes and span counts. */
        @WithDefault("false")
        @WithConverter(StrictBoolean.class)
        boolean enabled();
    }

    /** The default MicroProfile converter treats misspelled switches as false. */
    final class StrictBoolean implements Converter<Boolean> {
        @Override
        public Boolean convert(String value) {
            if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                throw new IllegalArgumentException("Expected true or false");
            }
            return Boolean.valueOf(value);
        }
    }
}

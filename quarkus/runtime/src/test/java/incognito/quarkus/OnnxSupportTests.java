package incognito.quarkus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OnnxSupportTests {

    @TempDir
    Path directory;

    record Settings(String downloadMode, Optional<Path> directory) implements IncognitoConfig.Onnx {
        public boolean enabled() { return true; }
        public String model() { return "pii-br"; }
        public int intraOpThreads() { return 2; }
        public int maxConcurrentInferences() { return 1; }
        public int maxPendingInferences() { return 16; }
        public Duration queueTimeout() { return Duration.ofSeconds(1); }
        public boolean metricsEnabled() { return false; }
    }

    @Test
    void offlineFailsWithPropertyDiagnosticsOnEmptyCache() {
        var config = new Settings("offline", Optional.of(directory));
        assertThatThrownBy(() -> OnnxSupport.open(config, new MetricsSupport()))
                .hasMessageContaining("quarkus.incognito.onnx.directory")
                .hasStackTraceContaining("Model missing in offline mode");
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void rejectsUnknownDownloadMode() {
        var config = new Settings("autoo", Optional.of(directory));
        assertThatThrownBy(() -> OnnxSupport.open(config, new MetricsSupport()))
                .hasMessageContaining("quarkus.incognito.onnx.download-mode");
    }

    @Test
    void autoChecksCachedFilesBeforeOpeningInference() throws Exception {
        Files.writeString(directory.resolve("vocab.txt"), "corrupt");
        Files.writeString(directory.resolve("model_int8.onnx"), "corrupt");
        var config = new Settings("auto", Optional.of(directory));
        assertThatThrownBy(() -> OnnxSupport.open(config, new MetricsSupport()))
                .hasMessageContaining("Unexpected local artifact");
    }
}

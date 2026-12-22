package incognito.setup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelSetupTests {

    private static final String WEIGHTS = "synthetic model";
    private static final String TOKENIZER = """
            {"model":{"vocab":{"São":2,"[UNK]":0,"João":1}}}
            """;
    private static final String VOCAB = "[UNK]\nJoão\nSão\n";
    private static final ModelSetup.Download NO_NETWORK = (source, target) -> {
        throw new AssertionError("Unexpected download");
    };

    @TempDir
    Path root;

    @Test
    void provisionsOnlyTheSelectedFilesAndReusesAVerifiedCache() throws Exception {
        var model = fixture("pii-br", TOKENIZER, VOCAB);
        var directory = root.resolve("cache/br");
        var requested = new ArrayList<String>();
        ModelSetup.install(directory, model, (source, file) -> {
            assertThat(directory).doesNotExist();
            requested.add(source.toString());
            Files.writeString(file, requested.size() == 1 ? WEIGHTS : TOKENIZER);
        });

        var base = "https://huggingface.co/brennocm/PII-BR/resolve/42f9202e1431c0daf8f1a8e7ab98db9097a3c280/";
        assertThat(requested).containsExactly(base + "onnx/model_int8.onnx", base + "tokenizer.json");
        assertThat(directory).isDirectoryContaining(path -> path.endsWith("model_int8.onnx"));
        assertThat(Files.readString(directory.resolve("vocab.txt"))).isEqualTo(VOCAB);
        assertThat(directory.resolve("tokenizer.json")).doesNotExist();
        ModelSetup.install(directory, model, NO_NETWORK);
    }

    @Test
    void keepsTheEnglishVocabularyByteForByteInAnInitiallyEmptyDirectory() throws Exception {
        var directory = Files.createDirectory(root.resolve("en"));
        var vocabulary = "[UNK]\r\nhello\r\nworld";
        var model = fixture("pii-distilbert-en", vocabulary, vocabulary);
        var requested = new ArrayList<String>();
        ModelSetup.install(directory, model, (source, file) -> {
            requested.add(source.toString());
            Files.writeString(file, file.endsWith("vocab.txt") ? vocabulary : WEIGHTS);
        });

        var base = "https://huggingface.co/ChadTollison/pii-distilbert-v5/resolve/65dff25ab51fd09349796ef93223d0f88e9a8951/";
        assertThat(requested).containsExactly(base + "onnx/model_quantized.onnx", base + "vocab.txt");
        assertThat(Files.readString(directory.resolve("vocab.txt"))).isEqualTo(vocabulary);
        ModelSetup.install(directory, model, NO_NETWORK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"model_int8.onnx", "vocab.txt"})
    void refusesToRefreshACorruptCache(String artifact) throws Exception {
        var model = fixture("pii-br", TOKENIZER, VOCAB);
        Files.writeString(root.resolve("model_int8.onnx"), WEIGHTS);
        Files.writeString(root.resolve("vocab.txt"), VOCAB);
        Files.writeString(root.resolve(artifact), "changed");

        assertThatThrownBy(() -> ModelSetup.install(root, model, NO_NETWORK))
                .isInstanceOf(IOException.class).hasMessageContaining(artifact);
        assertThat(Files.readString(root.resolve(artifact))).isEqualTo("changed");
    }

    @Test
    void preservesUnrelatedFilesAndRejectsIncompleteInstalls() throws Exception {
        var model = fixture("pii-br", TOKENIZER, VOCAB);
        Files.writeString(root.resolve("readme"), "keep");
        assertThatThrownBy(() -> ModelSetup.install(root, model, NO_NETWORK))
                .isInstanceOf(IOException.class).hasMessageContaining("model_int8.onnx");
        assertThat(Files.readString(root.resolve("readme"))).isEqualTo("keep");
    }

    @ParameterizedTest
    @ValueSource(strings = {"model_int8.onnx", "tokenizer.json", "vocab.txt"})
    void publishesNothingOnChecksumFailure(String artifact) throws Exception {
        var model = fixture("pii-br", TOKENIZER, artifact.equals("vocab.txt") ? "wrong" : VOCAB);
        assertThatThrownBy(() -> ModelSetup.install(root.resolve("br"), model, (source, file) -> {
            String payload = file.endsWith("model_int8.onnx") ? WEIGHTS : TOKENIZER;
            Files.writeString(file, file.endsWith(artifact) ? "corrupt" : payload);
        })).isInstanceOf(IOException.class).hasMessageContaining("SHA-256").hasMessageContaining(artifact);
        assertThat(root).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void verifiesAConcurrentInstallBeforeAcceptingIt(boolean complete) throws Exception {
        var directory = root.resolve("br");
        var model = fixture("pii-br", TOKENIZER, VOCAB);
        ModelSetup.Download racingDownload = (source, file) -> {
            if (file.endsWith("tokenizer.json")) {
                Files.createDirectory(directory);
                Files.writeString(directory.resolve("readme"), "keep");
                if (complete) {
                    Files.writeString(directory.resolve(model.weights()), WEIGHTS);
                    Files.writeString(directory.resolve("vocab.txt"), VOCAB);
                }
                Files.writeString(file, TOKENIZER);
            }
            else {
                Files.writeString(file, WEIGHTS);
            }
        };
        if (complete) {
            ModelSetup.install(directory, model, racingDownload);
        }
        else {
            assertThatThrownBy(() -> ModelSetup.install(directory, model, racingDownload))
                    .isInstanceOf(IOException.class).hasMessageContaining(model.weights());
        }
        assertThat(Files.readString(directory.resolve("readme"))).isEqualTo("keep");
        assertThat(root.toFile().list()).containsExactly("br");
    }

    @Test
    void removesStagedFilesAfterAnInterruptedDownload() throws Exception {
        var model = fixture("pii-br", TOKENIZER, VOCAB);
        assertThatThrownBy(() -> ModelSetup.install(root.resolve("br"), model, (source, file) -> {
            Files.writeString(file, WEIGHTS);
            if (file.endsWith("tokenizer.json")) {
                throw new InterruptedException();
            }
        })).isInstanceOf(InterruptedException.class);
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void declinesAMissingModelInOfflineMode() {
        var args = new String[]{root.resolve("untouched/br").toString(), "pii-br", "--offline=true"};
        assertThatThrownBy(() -> ModelSetup.main(args))
                .isInstanceOf(IOException.class).hasMessageContaining("offline");
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void refusesAnUnresolvedBuildFlagBeforeAnyDownload() {
        var args = new String[]{root.resolve("br").toString(), "pii-br", "--offline=unknown"};
        assertThatThrownBy(() -> ModelSetup.main(args))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Usage");
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void rejectsUnknownModelsAndMissingDirectory() {
        assertThatThrownBy(() -> ModelSetup.main(new String[]{root.toString(), "other", "--offline=false"}))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Usage");
        assertThatThrownBy(() -> ModelSetup.main(new String[0]))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Usage");
        assertThat(root).isEmptyDirectory();
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void setupAndStartupShareSeparatePerModelDirectories() throws Exception {
        var previous = System.setProperty("user.home", root.toString());
        try {
            var models = root.resolve(".cache/incognito/models");
            assertThatThrownBy(() -> ModelSetup.main(new String[]{"--recommended", "--offline=true"}))
                    .isInstanceOf(IOException.class).hasMessageContaining(models.resolve("pii-br").toString());
            var english = models.resolve("pii-distilbert-en");
            assertThatThrownBy(() -> ModelSetup.main(new String[]{"--model=pii-distilbert-en", "--offline=true"}))
                    .isInstanceOf(IOException.class).hasMessageContaining(english.toString());
            var spanish = models.resolve("ner-es");
            assertThatThrownBy(() -> ModelSetup.main(new String[]{"--model=ner-es", "--offline=true"}))
                    .isInstanceOf(IOException.class).hasMessageContaining(spanish.toString());
            assertThat(root).isEmptyDirectory();

            Files.createDirectories(english);
            Files.writeString(english.resolve("model_quantized.onnx"), WEIGHTS);
            Files.writeString(english.resolve("vocab.txt"), VOCAB);
            // Startup delegates the digest check to the detector. Standalone setup must still check it.
            assertThat(ModelSetup.resolve("pii-distilbert-en", null, "auto", NO_NETWORK)).isEqualTo(english);
            assertThatThrownBy(() -> ModelSetup.provision("pii-distilbert-en", null, true))
                    .isInstanceOf(IOException.class).hasMessageContaining("SHA-256");
            Files.createSymbolicLink(models.resolve("pii-br"), english);
            assertThatThrownBy(() -> ModelSetup.resolve("pii-br", null, "offline", NO_NETWORK))
                    .isInstanceOf(UncheckedIOException.class).hasMessageContaining("Expected a model directory");
        }
        finally {
            System.setProperty("user.home", previous);
        }
    }

    @Test
    void offlineIsTheDefaultAndTyposNeverEnableDownloads() {
        var target = root.resolve("missing");
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", target, null, NO_NETWORK))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("offline");
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", target, "offline", NO_NETWORK))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("offline");
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", target, "automatic", NO_NETWORK))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("download-mode");
        assertThatThrownBy(() -> ModelSetup.resolve("../untrusted", null, "auto", NO_NETWORK))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModelSetup.main(new String[]{"--recommended", "--offline=typo"}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void startupDownloadsOnlyPinnedArtifactsAndPublishesNothingOnFailure() {
        var requests = new ArrayList<String>();
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", root.resolve("model"), "auto", (source, file) -> {
            requests.add(source.toString());
            Files.writeString(file, WEIGHTS);
        })).isInstanceOf(UncheckedIOException.class).hasMessageContaining("SHA-256");
        assertThat(requests).containsExactly(ModelSetup.model("pii-br").resolve("onnx/model_int8.onnx").toString());
        assertThat(root).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 503})
    @Timeout(8)
    void reportsHttpErrorsOrTimesOutAStalledDownloadAndDiscardsStaging(int status) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sent = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(status, 100);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                sent.countDown();
                release.await(10, TimeUnit.SECONDS);
            }
            catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            var failure = assertThatThrownBy(() -> ModelSetup.resolve("pii-br", root.resolve("model"), "auto",
                    (source, file) -> ModelSetup.download(uri, file, Duration.ofSeconds(1))))
                    .isInstanceOf(UncheckedIOException.class);
            if (status == 200) {
                assertThat(sent.getCount()).isZero();
                failure.hasCauseInstanceOf(HttpTimeoutException.class);
            }
            else {
                failure.hasMessageContaining("HTTP " + status);
            }
            assertThat(root).isEmptyDirectory();
        }
        finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Test
    void startupRestoresTheInterruptAndDiscardsPartialFiles() {
        try {
            assertThatThrownBy(() -> ModelSetup.resolve("pii-br", root.resolve("model"), "auto", (source, file) -> {
                Files.writeString(file, WEIGHTS);
                throw new InterruptedException();
            })).isInstanceOf(IllegalStateException.class).hasCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        }
        finally {
            Thread.interrupted();
        }
        assertThat(root).isEmptyDirectory();
    }

    @Test
    void autoNeverRepairsAnIncompleteCache() throws IOException {
        var weights = Files.writeString(root.resolve("model_int8.onnx"), WEIGHTS);
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", root, "auto", NO_NETWORK))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("vocab.txt");
        assertThat(Files.readString(weights)).isEqualTo(WEIGHTS);
    }

    @Test
    void explicitOfflineDirectoryAllowsLinksWithoutRequiringAListing() throws IOException {
        var directory = Files.createDirectory(root.resolve("v1"));
        var current = Files.createSymbolicLink(root.resolve("current"), directory);
        var weights = Files.writeString(root.resolve("weights"), WEIGHTS);
        Files.createSymbolicLink(directory.resolve("model_int8.onnx"), weights);
        Files.writeString(directory.resolve("vocab.txt"), VOCAB);
        var posix = Files.getFileStore(directory).supportsFileAttributeView("posix");
        try {
            if (posix) {
                Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("--x------"));
            }
            assertThat(ModelSetup.resolve("pii-br", directory, null, NO_NETWORK)).isEqualTo(directory);
            assertThat(ModelSetup.resolve("pii-br", current, "offline", NO_NETWORK)).isEqualTo(current);
        }
        finally {
            if (posix) {
                Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
            }
        }
        assertThatThrownBy(() -> ModelSetup.provision("pii-br", current, true))
                .isInstanceOf(IOException.class).hasMessageContaining("Expected a model directory");
    }

    @Test
    void rejectsSymlinksInTheCache() throws IOException {
        var directory = Files.createDirectory(root.resolve("model"));
        var link = Files.createSymbolicLink(root.resolve("alias"), directory);
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", link, "auto", NO_NETWORK))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("Expected a model directory");
        var weights = Files.writeString(root.resolve("weights"), WEIGHTS);
        Files.createSymbolicLink(directory.resolve("model_int8.onnx"), weights);
        Files.writeString(directory.resolve("vocab.txt"), VOCAB);
        assertThatThrownBy(() -> ModelSetup.resolve("pii-br", directory, "auto", NO_NETWORK))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("model_int8.onnx");
    }

    private static ModelSetup.Model fixture(String name, String tokenizer, String vocabulary) throws Exception {
        var model = ModelSetup.model(name);
        return new ModelSetup.Model(model.repository(), model.revision(), model.weights(), digest(WEIGHTS),
                model.tokenizer(), digest(tokenizer), digest(vocabulary));
    }

    private static String digest(String content) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(sha.digest(content.getBytes(StandardCharsets.UTF_8)));
    }
}

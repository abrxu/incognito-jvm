package incognito.setup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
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
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void declinesAMissingModelInOfflineMode() {
        var previous = System.setProperty("incognito.setup.offline", "true");
        try {
            assertThatThrownBy(() -> ModelSetup.main(new String[]{root.resolve("br").toString()}))
                    .isInstanceOf(IOException.class).hasMessageContaining("offline");
            assertThat(root).isEmptyDirectory();
        }
        finally {
            if (previous == null) {
                System.clearProperty("incognito.setup.offline");
            }
            else {
                System.setProperty("incognito.setup.offline", previous);
            }
        }
    }

    @Test
    void rejectsUnknownModelsAndMissingDirectory() {
        assertThatThrownBy(() -> ModelSetup.main(new String[]{root.toString(), "other"}))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Usage");
        assertThatThrownBy(() -> ModelSetup.main(new String[0]))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Usage");
        assertThat(root).isEmptyDirectory();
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

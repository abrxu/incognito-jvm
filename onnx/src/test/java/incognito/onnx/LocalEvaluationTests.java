package incognito.onnx;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalEvaluationTests {

    @TempDir
    Path directory;

    @Test
    void evaluatesAllProfilesWithoutExposingRows() throws Exception {
        var file = directory.resolve("private-corpus.txt");
        Files.writeString(file, "⟦PERSON:joão⟧\n⟦PERSON:alice⟧\ncontrole", StandardCharsets.UTF_8);
        var rows = LocalEvaluation.load(file);
        Detector model = text -> switch (text) {
            case "joão" -> List.of(new Detector.Hit("PERSON", 0, 4));
            case "alice" -> List.of(new Detector.Hit("PERSON", 0, 2));
            case "controle" -> List.of(new Detector.Hit("PERSON", 0, 3));
            default -> List.of();
        };
        var buffer = new ByteArrayOutputStream();
        try (var output = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            LocalEvaluation.evaluate(model, rows, output);
        }
        String output = buffer.toString(StandardCharsets.UTF_8);
        assertThat(output.lines().toList()).containsExactly(
                "local STRICT examples=3 controls=1 TP=1 FP=2 FN=1 P=33.3 R=50.0 F1=40.0 covered=1/2 (50.0) partial=1 missed=0 incompleteRows=1 falseAlarms=1/1 exposedUnits=3/9 excessUnits=3/8 incompleteWithHits=1",
                "local BALANCED examples=3 controls=1 TP=1 FP=2 FN=1 P=33.3 R=50.0 F1=40.0 covered=1/2 (50.0) partial=1 missed=0 incompleteRows=1 falseAlarms=1/1 exposedUnits=3/9 excessUnits=3/8 incompleteWithHits=1",
                "local PERFORMANCE examples=3 controls=1 TP=0 FP=0 FN=2 P=- R=0.0 F1=0.0 covered=0/2 (0.0) partial=0 missed=2 incompleteRows=2 falseAlarms=0/1 exposedUnits=9/9 excessUnits=0/8 incompleteWithHits=0");
    }

    @Test
    void countsIncompleteMessagesWithHitsOncePerRow() throws Exception {
        var file = directory.resolve("private-corpus.txt");
        Files.writeString(file, String.join("\n",
                "⟦PERSON:joão silva⟧ e ⟦PERSON:alice⟧",
                "⟦PERSON:bruno⟧",
                "⟦PERSON:carla⟧",
                "⟦PERSON:diego⟧ passou",
                "controle"), StandardCharsets.UTF_8);
        var rows = LocalEvaluation.load(file);
        Detector model = text -> switch (text) {
            case "joão silva e alice" -> List.of(new Detector.Hit("PERSON", 0, 4), new Detector.Hit("PERSON", 13, 18));
            case "carla" -> List.of(new Detector.Hit("PERSON", 0, 5));
            case "diego passou" -> List.of(new Detector.Hit("PERSON", 6, 12));
            case "controle" -> List.of(new Detector.Hit("PERSON", 0, 3));
            default -> List.of();
        };
        var buffer = new ByteArrayOutputStream();
        try (var output = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            LocalEvaluation.evaluate(model, rows, output);
        }
        String output = buffer.toString(StandardCharsets.UTF_8);
        var strict = output.lines().filter(line -> line.startsWith("local STRICT ")).findFirst().orElseThrow();
        assertThat(strict).contains("incompleteRows=3").endsWith("incompleteWithHits=2");
        assertThat(output.lines().filter(line -> line.startsWith("local PERFORMANCE ")).findFirst().orElseThrow())
                .contains("incompleteRows=4").endsWith("incompleteWithHits=0");
        assertThat(output).doesNotContain("joão", "silva", "alice", "bruno", "carla", "diego", "passou", "controle");
    }

    @Test
    void acceptsPlainControlsAndBracketedObfuscations() throws Exception {
        var file = directory.resolve("private-corpus.txt");
        Files.writeString(file, "Status [OK]\n⟦EMAIL:test [at] example.org⟧", StandardCharsets.UTF_8);
        var rows = LocalEvaluation.load(file);
        assertThat(rows.getFirst().expected()).isEmpty();
        assertThat(rows.getLast().expected()).containsExactly(new Detector.Hit("EMAIL", 0, 21));
    }

    @Test
    void rejectsInvalidDatasetsBeforeLoadingModel() throws Exception {
        var file = directory.resolve("private-corpus.txt");
        for (String input : List.of("", "   ", "⟦PERSON:secret", "secret⟧", "⟦PERSON:⟧",
                "⟦person:secret⟧", "⟦PERSON:  ⟧", "⟦EMAIL: padded⟧", "⟦PERSON:secret\u00a0⟧",
                "⟦" + "A".repeat(49) + ":secret⟧", "[PERSON:secret]", "[[EMAIL|secret]]",
                "[PERSON:]", "[EMAIL:secret [at] example.org]", "⟦PERSON:secret⟧ and [EMAIL:secret]")) {
            Files.writeString(file, input, StandardCharsets.UTF_8);
            assertThatThrownBy(() -> LocalEvaluation.main(new String[]{"pt", "unused-model", file.toString()}))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Cannot read a valid UTF-8 labeled dataset")
                    .hasNoCause();
        }
        Files.write(file, new byte[]{(byte) 0xC3});
        assertThatThrownBy(() -> LocalEvaluation.main(new String[]{"en", "unused-model", file.toString()}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot read a valid UTF-8 labeled dataset")
                .hasNoCause();
    }

    @Test
    void rejectsUnknownLanguageAndWrongArgumentCount() {
        for (String[] args : List.of(new String[0], new String[]{"fr", "model", "file"},
                new String[]{"en", "model", "file", "extra"})) {
            assertThatThrownBy(() -> LocalEvaluation.main(args))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Usage: LocalEvaluation pt|en <model directory> <labeled text file>");
        }
    }

    @Test
    void hidesMissingDatasetAndModelPaths() throws Exception {
        var file = directory.resolve("private-corpus.txt");
        String model = directory.resolve("private-model").toString();
        assertThatThrownBy(() -> LocalEvaluation.main(new String[]{"en", model, file.toString()}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot read a valid UTF-8 labeled dataset")
                .hasNoCause();

        Files.writeString(file, "controle", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> LocalEvaluation.main(new String[]{"en", model, file.toString()}))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Local evaluation failed")
                .hasNoCause();
    }
}

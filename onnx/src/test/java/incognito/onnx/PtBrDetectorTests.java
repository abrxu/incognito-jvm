package incognito.onnx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import incognito.Detector.Hit;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PtBrDetectorTests {

    @Test
    void rejectsDifferentVocabularyBeforeLoadingWeights(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("vocab.txt"), "invalid");
        assertThatThrownBy(() -> new PtBrDetector(dir)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void preservesWholeWordUtf16BoundariesAcrossSubwords() {
        var tokenizer = new CasedWordPiece(List.of("Jo", "##ão", "Silva", "[UNK]"));
        var pieces = tokenizer.encode("🙂 João Silva");
        var logits = new float[6][19];
        logits[3][1] = 1;
        logits[4][2] = 1;
        assertThat(PtBrDetector.decode(pieces, logits)).containsExactly(new Hit("PERSON", 3, 13));
    }

    @Test
    void leavesQuotationMarksOutsideNamesAndPreservesApostrophes() {
        assertThat(WordPieceDetector.nameBounds("“D’Ávila”", new Hit("PERSON", 0, 9)))
                .isEqualTo(new Hit("PERSON", 1, 8));
        assertThat(WordPieceDetector.nameBounds("Ana»", new Hit("PERSON", 0, 4)))
                .isEqualTo(new Hit("PERSON", 0, 3));
        var address = new Hit("ADDRESS", 0, 4);
        assertThat(WordPieceDetector.nameBounds("Ana»", address)).isEqualTo(address);
        var punctuation = new Hit("PERSON", 0, 1);
        assertThat(WordPieceDetector.nameBounds("”", punctuation)).isEqualTo(punctuation);
    }

    @Test
    void neverSilentlyTruncatesLongText() {
        var tokenizer = new CasedWordPiece(List.of("a"));
        assertThatThrownBy(() -> tokenizer.encode("a ".repeat(511))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokenizer.encode("a".repeat(101))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void masksSyntheticPortugueseDataWithLocalModel() {
        var text = "Meu nome é João da Silva, meu CPF é 123.456.789-00 e meu e-mail é teste@example.org.";
        var start = System.nanoTime();
        var detector = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")));
        try (detector; var scope = new Scope()) {
            var loaded = System.nanoTime();
            assertThat(detector.detect(text)).containsExactly(new Hit("PERSON", 11, 24),
                    new Hit("CPF", 36, 50), new Hit("EMAIL", 66, 83));
            var protectedText = scope.detectAndProtect(text, detector);
            assertThat(protectedText.text()).doesNotContain("João", "Silva", "123.456", "example.org");
            var warm = System.nanoTime();
            for (int i = 0; i < 10; i++) {
                detector.detect(text);
            }
            System.out.printf("PT-BR load %.2f ms, mean of 10 warm detections %.2f ms%n",
                    (loaded - start) / 1e6, (System.nanoTime() - warm) / 1e7);
        }
        assertThatThrownBy(() -> detector.detect(text)).isInstanceOf(IllegalStateException.class);
    }
}

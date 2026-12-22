package incognito.onnx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OcrSampleTests {
    static final OcrBatch BATCH = new OcrBatch("ocr", 48, 14, Map.of(
            "portuguese", Map.of("PERSON", 17, "EMAIL", 5, "PHONE", 8, "ADDRESS", 6, "DATE_OF_BIRTH", 6,
                    "DOCUMENT", 5, "CPF", 5, "CNPJ", 3, "CEP", 5),
            "english", Map.of("PERSON", 9, "EMAIL", 5, "PHONE", 7, "ADDRESS", 7, "DATE_OF_BIRTH", 6,
                    "DOCUMENT", 6, "SSN", 4)));

    @Test
    void parsesCorruptedValuesInline() {
        var row = Corpus.parseBracketed("ocr", 1, "N0ME: [PERSON|Jo se Qu1ntao] CPFdo titular:[CPF|l23.456 .789-O1]");
        assertThat(row.text()).isEqualTo("N0ME: Jo se Qu1ntao CPFdo titular:l23.456 .789-O1");
        assertThat(row.expected()).containsExactly(new Detector.Hit("PERSON", 6, 19),
                new Detector.Hit("CPF", 34, 49));
        var piped = Corpus.parseBracketed("ocr", 2, "Cod [DOCUMENT|A|123|B]");
        assertThat(piped.text()).isEqualTo("Cod A|123|B");
        assertThat(piped.expected()).containsExactly(new Detector.Hit("DOCUMENT", 4, 11));
        assertThat(Corpus.parseBracketed("ocr", 3, "Pedido 123.456.789-01 sem rótulo").expected()).isEmpty();
    }

    @Test
    void rejectsMalformedBracketedAnnotations() {
        for (String annotated : List.of("a [PERSON|] b", "a [PERSON| Ana] b", "a [PERSON|Ana ] b",
                "a [person|Ana] b", "a [PERSON|Ana b", "a PERSON|Ana] b", "a [PERSON|x [EMAIL|y]] b",
                "a [PERSON:Ana] b", "a ⟦PERSON:Ana⟧ b", "[PERSON|Ana] [", "   ")) {
            assertThatThrownBy(() -> Corpus.parseBracketed("ocr", 1, annotated))
                    .as(annotated).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void verifiesFrozenFilesAndCounts() throws Exception {
        BATCH.verifyFrozenFilesAndCounts();
    }

    @BeforeAll
    static void reportInputs() throws Exception {
        BATCH.reportInputs();
    }

    @Test
    void rulesOnlyProfileKeepsLabeledFieldCoverage() throws IOException {
        BATCH.check("portuguese", DetectionProfile.PERFORMANCE, null, 60, 32, 515, new ScoreLimits(32, 7, 3, 55));
        BATCH.check("english", DetectionProfile.PERFORMANCE, null, 44, 23, 431, new ScoreLimits(23, 7, 4, 44));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseModelKeepsLabeledFieldCoverage() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            BATCH.check("portuguese", DetectionProfile.BALANCED, model, 60, 54, 44, new ScoreLimits(47, 36, 7, 203));
            BATCH.check("portuguese", DetectionProfile.STRICT, model, 60, 54, 37, new ScoreLimits(46, 49, 10, 535));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishModelKeepsLabeledFieldCoverage() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            BATCH.check("english", DetectionProfile.BALANCED, model, 44, 36, 76, new ScoreLimits(29, 43, 9, 156));
            BATCH.check("english", DetectionProfile.STRICT, model, 44, 36, 76, new ScoreLimits(24, 132, 11, 1269));
        }
    }
}

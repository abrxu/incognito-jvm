package incognito.onnx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import incognito.DetectionProfile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

class OcrHoldoutTests {
    static final OcrBatch BATCH = new OcrBatch("ocr-holdout", 80, 24, Map.of(
            "portuguese", Map.of("PERSON", 13, "EMAIL", 7, "PHONE", 13, "ADDRESS", 7, "DATE_OF_BIRTH", 14,
                    "DOCUMENT", 7, "CPF", 14, "CNPJ", 13, "CEP", 14),
            "english", Map.of("PERSON", 13, "EMAIL", 7, "PHONE", 16, "ADDRESS", 7, "DATE_OF_BIRTH", 16,
                    "DOCUMENT", 9, "SSN", 17)));

    @Test
    void verifyInputs() throws Exception {
        BATCH.verifyFrozenFilesAndCounts();
    }

    @BeforeAll
    static void reportInputs() throws Exception {
        BATCH.reportInputs();
    }

    @Test
    void rulesOnly() throws IOException {
        BATCH.check("portuguese", DetectionProfile.PERFORMANCE, null, 102, 38, 1018, new ScoreLimits(37, 10, 5, 63));
        BATCH.check("english", DetectionProfile.PERFORMANCE, null, 85, 35, 614, new ScoreLimits(35, 14, 7, 86));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            BATCH.check("portuguese", DetectionProfile.BALANCED, model, 102, 71, 120, new ScoreLimits(56, 121, 9, 127));
            BATCH.check("portuguese", DetectionProfile.STRICT, model, 102, 72, 113, new ScoreLimits(53, 138, 14, 348));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            BATCH.check("english", DetectionProfile.BALANCED, model, 85, 73, 90, new ScoreLimits(59, 52, 12, 245));
            BATCH.check("english", DetectionProfile.STRICT, model, 85, 73, 81, new ScoreLimits(52, 84, 20, 591));
        }
    }
}

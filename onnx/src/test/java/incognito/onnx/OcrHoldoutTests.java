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
        BATCH.measure("portuguese", DetectionProfile.PERFORMANCE, null, 102);
        BATCH.measure("english", DetectionProfile.PERFORMANCE, null, 85);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            BATCH.measure("portuguese", DetectionProfile.BALANCED, model, 102);
            BATCH.measure("portuguese", DetectionProfile.STRICT, model, 102);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            BATCH.measure("english", DetectionProfile.BALANCED, model, 85);
            BATCH.measure("english", DetectionProfile.STRICT, model, 85);
        }
    }
}

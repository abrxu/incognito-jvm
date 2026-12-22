package incognito.onnx;

import java.nio.file.Path;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class PrintedSampleTests {
    @BeforeAll
    static void verify() throws Exception {
        PrintedSample.verifyInputs();
    }

    @Test
    void readingsKeepAllLabelsAndControlsInOrder() throws Exception {
        for (String language : PrintedSample.LANGUAGES) {
            var clean = PrintedSample.rows(language, "clean");
            assertThat(clean).hasSize(48);
            assertThat(clean.stream().filter(row -> row.expected().isEmpty())).hasSize(16);
            for (String condition : PrintedSample.CONDITIONS) {
                var rows = PrintedSample.rows(language, condition);
                assertThat(rows).hasSameSizeAs(clean);
                for (var row : rows) {
                    var original = clean.get(row.line() - 1);
                    assertThat(row.text()).as("%s", row).isNotBlank();
                    assertThat(row.expected()).as("%s", row).hasSizeLessThanOrEqualTo(1)
                            .extracting(Detector.Hit::type)
                            .containsExactlyElementsOf(original.expected().stream().map(Detector.Hit::type).toList());
                }
            }
        }
    }

    @Test
    void rules() throws Exception {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        var spanish = Detector.combine(rules, Detector.spanish());
        for (String condition : PrintedSample.CONDITIONS) {
            for (String language : PrintedSample.LANGUAGES) {
                PrintedSample.score(language, condition, "PERFORMANCE", rules);
            }
            PrintedSample.score("spanish", condition, "PERFORMANCE+SPANISH", spanish);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws Exception {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            checkModel("portuguese", model);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws Exception {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            checkModel("english", model);
        }
    }

    private static void checkModel(String language, Detector model) throws Exception {
        for (var profile : java.util.List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            var detector = profile.detector(model);
            for (String condition : PrintedSample.CONDITIONS) {
                PrintedSample.score(language, condition, profile.name(), detector);
            }
        }
    }
}

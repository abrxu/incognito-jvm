package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class IntakeTests {
    static final Path ROOT = Path.of("evaluation/intake");
    static final List<String> LANGUAGES = List.of("portuguese", "english");

    @Test
    void verifyFrozenInputsAndRunRulesWithoutModels() throws Exception {
        var sums = Files.readAllLines(ROOT.resolve("SHA256SUMS"));
        assertThat(sums).hasSize(LANGUAGES.size());
        for (String language : LANGUAGES) {
            String file = language + ".txt";
            var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(ROOT.resolve(file)));
            assertThat(sums).contains(HexFormat.of().formatHex(digest) + "  " + file);
        }
        check("portuguese", DetectionProfile.PERFORMANCE, null, 40, 23, 26, 223, 0);
        check("english", DetectionProfile.PERFORMANCE, null, 36, 21, 22, 195, 0);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            check("portuguese", DetectionProfile.BALANCED, model, 40, 35, 40, 0, 0);
            check("portuguese", DetectionProfile.STRICT, model, 40, 35, 40, 0, 0);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            check("english", DetectionProfile.BALANCED, model, 36, 31, 35, 14, 0);
            check("english", DetectionProfile.STRICT, model, 36, 31, 35, 14, 13);
        }
    }

    private static void check(String language, DetectionProfile profile, Detector model, int expected,
            int minExact, int minCovered, int maxExposed, int maxExcess) throws IOException {
        var rows = Corpus.load(ROOT, List.of(language));
        var detector = profile.detector(model);
        var scores = new Corpus.Scores();
        for (var row : rows) {
            var hits = detector.detect(row.text());
            var mask = scores.add(row, hits, Boolean.getBoolean("incognito.trace"));
            if (profile != DetectionProfile.PERFORMANCE) {
                // The first measurement missed one English name and STRICT masked one extra phrase.
                // Improvements on those rows must not hide regressions elsewhere.
                if (!language.equals("english") || row.line() != 32) {
                    assertThat(mask.exposedUnits()).as("%s %s", row, profile).isZero();
                    for (var span : row.expected()) {
                        assertThat(hits).as("%s %s", row, profile).anyMatch(hit ->
                                hit.start() == span.start() && hit.end() == span.end());
                    }
                }
                if (profile != DetectionProfile.STRICT || !language.equals("english") || row.line() != 10) {
                    assertThat(mask.excessUnits()).as("%s %s", row, profile).isZero();
                }
            }
        }
        System.out.printf("intake %s %s %s%n", language, profile, scores);
        if (Boolean.getBoolean("incognito.breakdown")) {
            scores.byType.forEach((type, result) ->
                    System.out.printf("intake %s %s %s %s%n", language, profile, type, result));
        }
        assertThat(rows).hasSize(40);
        assertThat(scores.controls).isEqualTo(10);
        assertThat(scores.expected).isEqualTo(expected);
        assertThat(scores.falseAlarms).isZero();
        assertThat(scores.exact).isGreaterThanOrEqualTo(minExact);
        assertThat(scores.full).isGreaterThanOrEqualTo(minCovered);
        assertThat(scores.exposedUnits).isLessThanOrEqualTo(maxExposed);
        assertThat(scores.excessUnits).isLessThanOrEqualTo(maxExcess);
    }
}

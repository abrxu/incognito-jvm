package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class IntakeTests {
    static final Path ROOT = Path.of("evaluation/intake");
    static final List<String> LANGUAGES = List.of("portuguese", "english");
    // These subtypes are explicit in the text. Keep the original DOCUMENT labels for scoring.
    private static final Map<Integer, String> PORTUGUESE_DOCUMENTS = Map.of(
            6, "RG", 11, "PASSPORT", 20, "RG", 26, "PASSPORT", 35, "DRIVER_LICENSE");

    @Test
    void verifyFrozenInputsAndRunRulesWithoutModels() throws Exception {
        var sums = Files.readAllLines(ROOT.resolve("SHA256SUMS"));
        assertThat(sums).hasSize(LANGUAGES.size());
        for (String language : LANGUAGES) {
            String file = language + ".txt";
            var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(ROOT.resolve(file)));
            assertThat(sums).contains(HexFormat.of().formatHex(digest) + "  " + file);
        }
        // Five PT-BR documents have coarse labels. Specific subtypes count as unmatched.
        check("portuguese", DetectionProfile.PERFORMANCE, null, 40, 28, 207, new ScoreLimits(23, 5, 0, 0));
        check("english", DetectionProfile.PERFORMANCE, null, 36, 23, 181, new ScoreLimits(22, 1, 0, 0));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            // U8S8 saturation on AVX2 used to lose the entire name before profile rules ran.
            var reservation = Corpus.load(ROOT, List.of("portuguese")).getFirst();
            assertThat(model.detect(reservation.text())).containsExactlyElementsOf(reservation.expected());
            check("portuguese", DetectionProfile.BALANCED, model, 40, 40, 0, new ScoreLimits(35, 5, 0, 0));
            check("portuguese", DetectionProfile.STRICT, model, 40, 40, 0, new ScoreLimits(35, 5, 0, 0));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            check("english", DetectionProfile.BALANCED, model, 36, 36, 0, new ScoreLimits(32, 4, 0, 0));
            check("english", DetectionProfile.STRICT, model, 36, 36, 0, new ScoreLimits(32, 5, 0, 13));
        }
    }

    private static void check(String language, DetectionProfile profile, Detector model, int expected,
            int minCovered, int maxExposed, ScoreLimits limits) throws IOException {
        var rows = Corpus.load(ROOT, List.of(language));
        var detector = profile.detector(model);
        var scores = new Corpus.Scores();
        int incompleteWithHits = 0;
        for (var row : rows) {
            var hits = detector.detect(row.text());
            var mask = scores.add(row, hits, Boolean.getBoolean("incognito.trace"));
            if (language.equals("portuguese") && PORTUGUESE_DOCUMENTS.containsKey(row.line())) {
                var span = row.expected().getFirst();
                assertThat(span.type()).isEqualTo("DOCUMENT");
                assertThat(hits).as("%s %s", row, profile).contains(
                        new Detector.Hit(PORTUGUESE_DOCUMENTS.get(row.line()), span.start(), span.end()));
            }
            if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                incompleteWithHits++;
            }
            if (profile != DetectionProfile.PERFORMANCE) {
                assertThat(mask.exposedUnits()).as("%s %s", row, profile).isZero();
                for (var span : row.expected()) {
                    assertThat(hits).as("%s %s", row, profile).anyMatch(hit ->
                            hit.start() == span.start() && hit.end() == span.end());
                }
                // Only this English STRICT case may still mask extra text.
                if (profile != DetectionProfile.STRICT || !language.equals("english") || row.line() != 10) {
                    assertThat(mask.excessUnits()).as("%s %s", row, profile).isZero();
                }
            }
        }
        System.out.printf("intake %s %s %s incompleteWithHits=%d%n",
                language, profile, scores, incompleteWithHits);
        if (Boolean.getBoolean("incognito.breakdown")) {
            scores.byType.forEach((type, result) ->
                    System.out.printf("intake %s %s %s %s%n", language, profile, type, result));
        }
        assertThat(rows).hasSize(40);
        assertThat(scores.controls).isEqualTo(10);
        assertThat(scores.expected).isEqualTo(expected);
        limits.verify(language + " " + profile, scores);
        assertThat(scores.full).isGreaterThanOrEqualTo(minCovered);
        assertThat(scores.exposedUnits).isLessThanOrEqualTo(maxExposed);
    }
}

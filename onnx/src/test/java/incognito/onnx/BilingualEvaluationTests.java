package incognito.onnx;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BilingualEvaluationTests {

    private static final Path ROOT = Path.of("src/test/resources/bilingual");

    @Test
    void validatesBilingualFixturesWithoutModels() throws Exception {
        var datasets = List.of("english", "portuguese", "evasions-en", "evasions-pt");
        for (var dataset : datasets) {
            var rows = Corpus.load(ROOT, List.of(dataset));
            boolean evasion = dataset.startsWith("evasions-");
            assertThat(rows).as(dataset).hasSize(evasion ? 20 : 32);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())).as(dataset).hasSize(evasion ? 4 : 6);
            assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum()).as(dataset).isEqualTo(evasion ? 32 : 53);
        }
        assertThat(Corpus.load(ROOT, datasets)).extracting(Corpus.Example::text).doesNotHaveDuplicates();
    }

    @Test
    void checksRulesWithoutModels() throws Exception {
        rules("portuguese", 28, 28, 0);
        rules("english", 28, 27, 1);
        rules("evasions-pt", 24, 24, 1);
        rules("evasions-en", 24, 24, 1);
    }

    private static void rules(String dataset, int minimumCovered, int minimumExact, int maximumUnmatched)
            throws Exception {
        var rows = Corpus.load(ROOT, List.of(dataset));
        var scores = measure(dataset + " performance", DetectionProfile.PERFORMANCE.detector(null), rows);
        assertThat(scores.full).as("%s rules coverage", dataset).isGreaterThanOrEqualTo(minimumCovered);
        assertThat(scores.exact).as("%s rules exact", dataset).isGreaterThanOrEqualTo(minimumExact);
        assertThat(scores.predicted - scores.exact).as("%s rules unmatched", dataset).isLessThanOrEqualTo(maximumUnmatched);
        assertThat(scores.falseAlarms).as("%s rules control alarms", dataset).isZero();
        assertThat(scores.excessUnits).as("%s rules excess", dataset).isZero();
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void evaluatesPortuguese() throws Exception {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            evaluate("portuguese", model, 48, 0, 0);
            evaluate("evasions-pt", model, 25, 0, 0);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void evaluatesEnglish() throws Exception {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            evaluate("english", model, 52, 0, 0);
            evaluate("evasions-en", model, 30, 2, 13);
        }
    }

    private static void evaluate(String dataset, Detector model, int minimumExact, int maximumAlarms,
            int maximumExcess) throws Exception {
        var rows = Corpus.load(ROOT, List.of(dataset));
        var direct = measure(dataset + " direct", model, rows);
        var balanced = measure(dataset + " balanced", DetectionProfile.BALANCED.detector(model), rows);
        var strict = measure(dataset + " strict", DetectionProfile.STRICT.detector(model), rows);
        assertThat(balanced.full).as("%s balanced coverage", dataset).isEqualTo(balanced.expected);
        assertThat(strict.full).as("%s strict coverage", dataset).isEqualTo(strict.expected);
        assertThat(balanced.exact).as("%s balanced exact", dataset).isGreaterThanOrEqualTo(minimumExact);
        assertThat(strict.exact).as("%s strict exact", dataset).isGreaterThanOrEqualTo(minimumExact);
        assertThat(balanced.predicted - balanced.exact).as("%s balanced false positives", dataset)
                .isLessThanOrEqualTo(direct.predicted - direct.exact);
        assertThat(balanced.falseAlarms).as("%s balanced control alarms", dataset).isLessThanOrEqualTo(maximumAlarms);
        assertThat(strict.falseAlarms).as("%s strict control alarms", dataset).isLessThanOrEqualTo(maximumAlarms);
        assertThat(balanced.excessUnits).as("%s balanced excess", dataset).isLessThanOrEqualTo(maximumExcess);
        assertThat(strict.excessUnits).as("%s strict excess", dataset).isLessThanOrEqualTo(maximumExcess);
    }

    private static Corpus.Scores measure(String name, Detector detector, List<Corpus.Example> rows) {
        var scores = new Corpus.Scores();
        boolean trace = Boolean.getBoolean("incognito.bilingual.trace");
        if (trace) {
            System.out.println(name);
        }
        int tokenized = 0;
        for (var row : rows) {
            try (var scope = new Scope()) {
                var hits = detector.detect(row.text());
                scores.add(row, hits, trace);
                if (trace && row.expected().isEmpty() && !hits.isEmpty()) {
                    System.out.printf("%s control flagged%n", row);
                }
                var masked = scope.detectAndProtect(row.text(), ignored -> hits);
                assertThat(masked.tokens()).as("%s %s", name, row).hasSize(hits.size());
                if (!masked.tokens().isEmpty()) {
                    tokenized++;
                    assertThatThrownBy(() -> scope.restore(masked.text(), Set.of()))
                            .as("%s %s", name, row).isInstanceOf(IllegalArgumentException.class);
                }
                var restored = scope.restore(masked.text(), Set.copyOf(masked.tokens()));
                assertThat(restored.equals(row.text())).as("%s %s round trip", name, row).isTrue();
            }
        }
        System.out.printf("%s %s controls=%d roundTrips=%d tokenized=%d%n", name, scores, scores.controls, rows.size(), tokenized);
        return scores;
    }
}

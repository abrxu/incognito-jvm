package incognito.onnx;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Detector.Hit;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvaluationTests {

    private static final Path ROOT = Path.of("src/test/resources/evaluation");

    @Test
    void distinguishesPrivacyCoverageFromExactSpanAccuracy() {
        var row = Corpus.parse("fixture", 1, "😃⟦PERSON:Ana⟧ ⟦PHONE:000⟧, ⟦CPF:111⟧.");
        var scores = new Corpus.Scores();
        scores.add(row, List.of(new Hit("PERSON", 2, 4), new Hit("PERSON", 4, 5), new Hit("OTHER", 6, 8)), false);
        assertThat(scores.exact).isZero();
        assertThat(scores.full).isOne();
        assertThat(scores.partial).isOne();
        assertThat(scores.leakedExamples).isOne();
        assertThat(scores.expected).isEqualTo(3);
    }

    @Test
    void handlesDuplicatePredictionsAndRejectsMalformedGold() {
        var row = Corpus.parse("fixture", 1, "⟦PERSON:Ana⟧");
        var scores = new Corpus.Scores();
        scores.add(row, List.of(row.expected().getFirst(), row.expected().getFirst()), false);
        assertThat(scores.exact).isOne();
        assertThat(scores.predicted).isEqualTo(2);
        assertThatThrownBy(() -> Corpus.parse("fixture", 1, "⟦PERSON:Anna"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatesDatasetShape() throws Exception {
        var rows = Corpus.load(ROOT);
        assertThat(rows).hasSize(60);
        assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(15);
        assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum()).isEqualTo(80);
    }

    @Test
    void validatesHoldoutSeparately() throws Exception {
        var rows = Corpus.load(ROOT, List.of("holdout"));
        assertThat(rows).hasSize(20);
        assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(5);
        assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum()).isEqualTo(30);
        assertThat(rows.stream().map(Corpus.Example::text))
                .doesNotContainAnyElementsOf(Corpus.load(ROOT).stream().map(Corpus.Example::text).toList());
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void preservesProfileCoverageAndAuthorizedRoundTrips() throws Exception {
        var development = Corpus.load(ROOT);
        var holdout = Corpus.load(ROOT, List.of("holdout"));
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            var balanced = DetectionProfile.BALANCED.detector(model);
            var strict = DetectionProfile.STRICT.detector(model);
            verify("balanced development", balanced, development, 80, 4);
            verify("strict development", strict, development, 80, 8);
            verify("balanced holdout", balanced, holdout, 28, 2);
            verify("strict holdout", strict, holdout, 29, 4);
        }
    }

    private static void verify(String name, Detector detector, List<Corpus.Example> rows,
            int minimumCoverage, int maximumFalseAlarms) {
        var scores = new Corpus.Scores();
        for (var row : rows) {
            try (var scope = new Scope()) {
                var protectedText = scope.detectAndProtect(row.text(), input -> {
                    var hits = detector.detect(input);
                    scores.add(row, hits, false);
                    return hits;
                });
                var allowed = Set.copyOf(protectedText.tokens());
                if (!allowed.isEmpty()) {
                    assertThatThrownBy(() -> scope.restore(protectedText.text(), Set.of()))
                            .as("%s %s", name, row).isInstanceOf(IllegalArgumentException.class);
                }
                String restored = scope.restore(protectedText.text(), allowed);
                assertThat(restored.equals(row.text())).as("%s %s round trip", name, row).isTrue();
            }
        }
        assertThat(scores.full).as("%s covered spans", name).isGreaterThanOrEqualTo(minimumCoverage);
        assertThat(scores.falseAlarms).as("%s negative rows", name).isLessThanOrEqualTo(maximumFalseAlarms);
    }
}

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
    void countsTypedErrorsAndUsesTheUnionForCoverageAndExcess() {
        var row = Corpus.parse("fixture", 1, "😃⟦PERSON:Ana⟧ ⟦PHONE:000⟧, ⟦CPF:111⟧.");
        var scores = new Corpus.Scores();
        // A wrong type, a duplicate exact prediction and a fragment crossing into public text.
        var mask = scores.add(row, List.of(new Hit("ADDRESS", 2, 5), new Hit("PHONE", 6, 9),
                new Hit("PHONE", 6, 9), new Hit("CPF", 12, 15), new Hit("CPF", 13, 15)), false);
        assertThat(mask).isEqualTo(new Corpus.Mask(9, 1, 1,
                Set.of(new Hit("PERSON", 2, 5), new Hit("PHONE", 6, 9))));
        assertThat(scores.byType.get("ADDRESS").toString()).startsWith("TP=0 FP=1 FN=0 P=0.0 R=- F1=0.0");
        assertThat(scores.byType.get("PERSON").toString()).startsWith("TP=0 FP=0 FN=1 P=- R=0.0 F1=0.0 covered=1/1");
        assertThat(scores.byType.get("PHONE").toString()).startsWith("TP=1 FP=1 FN=0 P=50.0 R=100.0 F1=66.7");
        assertThat(scores.byType.get("CPF").partial).isOne();
        assertThat(scores.exact).isOne();
        assertThat(scores.full).isEqualTo(2);
        assertThat(scores.partial).isOne();
        assertThat(scores.falseAlarms).isZero();

        var control = Corpus.parse("fixture", 2, "😃ok");
        scores.add(control, List.of(new Hit("OTHER", 0, 2), new Hit("OTHER", 0, 3)), false);
        assertThat(scores.falseAlarms).isOne();
        assertThat(scores.controls).isOne();
        assertThat(scores.labeledUnits).isEqualTo(9);
        assertThat(scores.publicUnits).isEqualTo(10);
        assertThat(scores.exposedUnits).isOne();
        assertThat(scores.excessUnits).isEqualTo(4);
        assertThat(scores.leakedExamples).isOne();
    }

    @Test
    void rejectsFragmentationEvenWhenCoverageAndExactCountStayTheSame() {
        var row = Corpus.parse("fixture", 1, "⟦PERSON:Ada⟧ ⟦PHONE:000⟧");
        var name = row.expected().getFirst();
        var original = new Corpus.Scores();
        original.add(row, List.of(name, new Hit("SENSITIVE", 4, 7)), false);
        var split = new Corpus.Scores();
        split.add(row, List.of(name, new Hit("SENSITIVE", 4, 5), new Hit("SENSITIVE", 5, 7)), false);
        assertThat(split.full).isEqualTo(original.full);
        assertThat(split.exact).isEqualTo(original.exact);
        var limits = new ScoreLimits(1, 1, 0, 0);
        limits.verify("original", original);
        assertThatThrownBy(() -> limits.verify("split", split))
                .isInstanceOf(AssertionError.class).hasMessageContaining("split unmatched predictions");
    }

    @Test
    void validatesAllPredictionsBeforeIncrementingCounters() {
        var row = Corpus.parse("fixture", 1, "⟦PERSON:Ana⟧");
        var scores = new Corpus.Scores();
        for (var invalid : List.of(new Hit("PERSON", -1, 1), new Hit("PERSON", 1, 1), new Hit("PERSON", 0, 4),
                new Hit(null, 0, 3), new Hit("secret", 0, 3))) {
            assertThatThrownBy(() -> scores.add(row, List.of(row.expected().getFirst(), invalid), false))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(scores.predicted).isZero();
        assertThat(scores.expected).isZero();
        assertThat(scores.byType).isEmpty();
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
            verify("balanced development", balanced, development, 80, 4, 44);
            verify("strict development", strict, development, 79, 8, 115);
            verify("balanced holdout", balanced, holdout, 28, 2, 30);
            verify("strict holdout", strict, holdout, 24, 4, 94);
        }
    }

    private static void verify(String name, Detector detector, List<Corpus.Example> rows,
            int minimumExact, int maximumFalseAlarms, int maximumExcess) {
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
        assertThat(scores.full).as("%s covered spans", name).isEqualTo(scores.expected);
        assertThat(scores.exact).as("%s exact", name).isGreaterThanOrEqualTo(minimumExact);
        assertThat(scores.excessUnits).as("%s excess", name).isLessThanOrEqualTo(maximumExcess);
        assertThat(scores.falseAlarms).as("%s negative rows", name).isLessThanOrEqualTo(maximumFalseAlarms);
    }
}

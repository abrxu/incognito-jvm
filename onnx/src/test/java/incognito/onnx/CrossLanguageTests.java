package incognito.onnx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class CrossLanguageTests {

    private static final Path ROOT = Path.of("evaluation/cross-language");
    private static final Pattern PUBLIC_CODE = Pattern.compile("\\d{3,}");

    @Test
    void verifiesFrozenFixturesWithoutModels() throws Exception {
        var sums = Files.readAllLines(ROOT.resolve("SHA256SUMS"));
        assertThat(sums).hasSize(CrossLanguageEvaluation.INPUTS.size());
        var texts = new HashSet<String>();
        for (var input : CrossLanguageEvaluation.INPUTS) {
            var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(ROOT.resolve(input + ".txt")));
            assertThat(sums).contains(HexFormat.of().formatHex(digest) + "  " + input + ".txt");
            int pairedRows = input.equals("mixed") ? 10 : 9;
            var rows = Corpus.load(ROOT, List.of(input));
            assertThat(rows).as(input).hasSize(20);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())).as(input).hasSize(6);
            assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum()).as(input).isEqualTo(21);
            assertThat(rows.stream().filter(CrossLanguageTests::publicCodeOutsideLabels)).as(input).hasSize(pairedRows + 6);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())
                    .allMatch(row -> publicCodeOutsideLabels(row))).as(input).isTrue();
            assertThat(rows.stream().filter(row -> !row.expected().isEmpty())
                    .filter(CrossLanguageTests::publicCodeOutsideLabels)).as(input).hasSize(pairedRows);
            rows.forEach(row -> assertThat(texts.add(row.text())).as("%s %s", input, row).isTrue());
        }
    }

    @Test
    void aggregatesUnitsAndControlsByInputAndDetector() throws Exception {
        Detector everything = text -> List.of(new Detector.Hit("PERSON", 0, text.length()));
        var rows = Corpus.load(ROOT, List.of("mixed"));
        var result = CrossLanguageEvaluation.measure("mixed", "everything", everything, rows);
        assertThat(result.controlsFlagged()).isEqualTo(6);
        assertThat(result.flaggedControlLines()).containsExactly(2, 3, 4, 5, 6, 20);
        assertThat(result.positiveRows()).isEqualTo(14);
        assertThat(result.excessUnits()).isEqualTo(result.publicUnits());
        assertThat(result.exposedUnits()).isZero();
        assertThat(result.covered()).isEqualTo(21);
        assertThat(result.exact()).isZero();

        var silent = CrossLanguageEvaluation.measure("mixed", "silent", text -> List.of(), rows);
        assertThat(silent.controlsFlagged()).isZero();
        assertThat(silent.excessUnits()).isZero();
        assertThat(silent.exposedUnits()).isEqualTo(silent.labeledUnits());
    }

    @Test
    void measuresRulesAloneWithoutModels() throws Exception {
        var results = CrossLanguageEvaluation.evaluate(ROOT, Map.of());
        assertThat(results).extracting(CrossLanguageEvaluation.Result::detector).containsOnly("rules");
        assertThat(results).extracting(CrossLanguageEvaluation.Result::controlsFlagged).containsOnly(0);
        assertThat(results).extracting(CrossLanguageEvaluation.Result::excessUnits).containsOnly(0L);
        assertThat(results).extracting(CrossLanguageEvaluation.Result::exact).containsExactly(13, 8, 11);
        assertThat(results).extracting(CrossLanguageEvaluation.Result::covered).containsExactly(14, 12, 12);
        assertThat(results).extracting(CrossLanguageEvaluation.Result::exposedUnits).containsExactly(86L, 113L, 110L);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void measuresPortugueseModel() throws Exception {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            var results = CrossLanguageEvaluation.evaluate(ROOT, Map.of("balanced-pt", model));
            var balanced = results.stream().filter(result -> result.detector().equals("balanced-pt")).toList();
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::input)
                    .containsExactly("portuguese", "english", "mixed");
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::controlsFlagged).containsOnly(0);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::excessUnits).containsOnly(0L);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::exposedUnits).containsExactly(10L, 34L, 28L);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::exact).containsExactly(18, 14, 17);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::covered).containsExactly(20, 18, 18);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void measuresEnglishModel() throws Exception {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            var results = CrossLanguageEvaluation.evaluate(ROOT, Map.of("balanced-en", model));
            var balanced = results.stream().filter(result -> result.detector().equals("balanced-en")).toList();
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::input)
                    .containsExactly("portuguese", "english", "mixed");
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::flaggedControlLines)
                    .containsExactly(List.of(4, 5, 6), List.of(2, 4, 6), List.of(4, 5, 6));
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::excessUnits)
                    .containsExactly(44L, 15L, 36L);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::exposedUnits).containsExactly(10L, 2L, 10L);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::exact).containsExactly(18, 15, 17);
            assertThat(balanced).extracting(CrossLanguageEvaluation.Result::covered).containsExactly(20, 20, 20);
        }
    }

    private static boolean publicCodeOutsideLabels(Corpus.Example row) {
        var unlabeled = new StringBuilder(row.text());
        for (int index = row.expected().size() - 1; index >= 0; index--) {
            var hit = row.expected().get(index);
            unlabeled.replace(hit.start(), hit.end(), " ");
        }
        return PUBLIC_CODE.matcher(unlabeled).find();
    }
}

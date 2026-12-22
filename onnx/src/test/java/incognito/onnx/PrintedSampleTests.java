package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class PrintedSampleTests {
    private record Suite(PrintedSample sample, String language, String condition, String profile) {}
    private record Limits(ScoreLimits scores, int exposed, Set<Integer> incomplete, Set<Integer> alarms) {}
    private static final Map<Suite, Limits> LIMITS = new HashMap<>();

    private static final List<PrintedSample> NAME_SAMPLES = List.of(PrintedSample.TRANSFER, PrintedSample.REPLICATION,
            PrintedSample.FIELD, PrintedSample.SEALED);

    @BeforeAll
    static void verify() throws Exception {
        for (var sample : PrintedSample.values()) {
            sample.verifyInputs();
            readLimits(sample);
        }
    }

    private static void readLimits(PrintedSample sample) throws IOException {
        int initial = LIMITS.size();
        for (String line : Files.readAllLines(sample.root.resolve("limits.tsv")).stream().skip(1).toList()) {
            var data = line.split("\t");
            assertThat(data).hasSize(9);
            var suite = new Suite(sample, data[0], data[1], data[2]);
            var alarms = numbers(data[8]);
            var scores = new ScoreLimits(Integer.parseInt(data[3]), Integer.parseInt(data[4]),
                    alarms.size(), Integer.parseInt(data[6]));
            var limits = new Limits(scores, Integer.parseInt(data[5]), numbers(data[7]), alarms);
            assertThat(LIMITS.put(suite, limits)).as("duplicate %s", suite).isNull();
        }
        assertThat(LIMITS).as("limits including %s", sample).hasSize(initial + (NAME_SAMPLES.contains(sample) ? 27 : 24));
    }

    private static Set<Integer> numbers(String cell) {
        return cell.equals("-") ? Set.of()
                : Arrays.stream(cell.split(",")).map(Integer::parseInt).collect(Collectors.toSet());
    }

    private static void check(String language, String condition, String profile, Detector detector) throws IOException {
        for (var sample : PrintedSample.values()) {
            check(new Suite(sample, language, condition, profile), detector);
        }
    }

    private static void check(Suite suite, Detector detector) throws IOException {
        var limits = LIMITS.get(suite);
        assertThat(limits).as("limits for %s", suite).isNotNull();
        var result = suite.sample().score(suite.language(), suite.condition(), suite.profile(), detector);
        limits.scores().verify(suite.toString(), result.scores());
        assertThat(result.scores().exposedUnits).as("exposed units in %s", suite).isLessThanOrEqualTo(limits.exposed());
        // A gain on a different line must not compensate for a new leak or false alarm.
        assertThat(result.incomplete()).as("incomplete in %s", suite).isSubsetOf(limits.incomplete());
        assertThat(result.alarms()).as("alarms in %s", suite).isSubsetOf(limits.alarms());
    }

    @Test
    void readingsKeepAllLabelsAndControlsInOrder() throws Exception {
        for (var sample : PrintedSample.values()) {
            checkReadings(sample);
        }
    }

    private static void checkReadings(PrintedSample sample) throws IOException {
        for (String language : PrintedSample.LANGUAGES) {
            var clean = sample.rows(language, "clean");
            assertThat(clean).hasSize(sample.positives + sample.controls);
            assertThat(clean.stream().filter(row -> row.expected().isEmpty())).hasSize(sample.controls);
            for (String condition : PrintedSample.CONDITIONS) {
                var rows = sample.rows(language, condition);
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
                check(language, condition, "PERFORMANCE", rules);
            }
            check("spanish", condition, "PERFORMANCE+SPANISH", spanish);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws Exception {
        var directory = Path.of(System.getProperty("incognito.ptbr.directory"));
        if (Boolean.getBoolean("incognito.ocr.pairs")) {
            PrintedSample.reportModel("portuguese", directory, "model_int8.onnx", PrintedSample.values());
        }
        try (var model = new PtBrDetector(directory)) {
            checkModel("portuguese", model);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws Exception {
        var directory = Path.of(System.getProperty("incognito.en.directory"));
        if (Boolean.getBoolean("incognito.ocr.pairs")) {
            PrintedSample.reportModel("english", directory, "model_quantized.onnx", PrintedSample.values());
        }
        try (var model = new EnglishDetector(directory)) {
            checkModel("english", model);
            var balanced = DetectionProfile.BALANCED.detector(model);
            checkOperations("english", balanced, 16, 10, 131);
            checkOperations("check", balanced, 12, 12, 160);
        }
    }

    private static void checkOperations(String file, Detector detector, int positives, int maximumAlarms,
            int maximumExcess) throws IOException {
        var scores = new Corpus.Scores();
        for (var row : LocalEvaluation.load(Path.of("evaluation/scans/operations", file + ".txt"))) {
            scores.add(row, detector.detect(row.text()), false);
        }
        assertThat(scores.controls).isEqualTo(positives);
        assertThat(scores.expected).isEqualTo(positives);
        assertThat(scores.full).as("English values in %s", file).isEqualTo(positives);
        assertThat(scores.falseAlarms).as("English controls in %s", file).isLessThanOrEqualTo(maximumAlarms);
        assertThat(scores.excessUnits).as("English excess in %s", file).isLessThanOrEqualTo(maximumExcess);
    }

    @Test
    @Tag("spanish-model")
    @EnabledIfSystemProperty(named = "incognito.es.directory", matches = ".+")
    void spanishNames() throws Exception {
        var directory = Path.of(System.getProperty("incognito.es.directory"));
        if (Boolean.getBoolean("incognito.ocr.pairs")) {
            PrintedSample.reportModel("spanish", directory, "model_quantized.onnx",
                    NAME_SAMPLES.toArray(PrintedSample[]::new));
        }
        try (var model = new SpanishDetector(directory)) {
            var detector = PrintedSample.spanishWithNames(model);
            for (var sample : NAME_SAMPLES) {
                for (String condition : PrintedSample.CONDITIONS) {
                    check(new Suite(sample, "spanish", condition, "BALANCED+SPANISH"), detector);
                }
            }
        }
    }

    private static void checkModel(String language, Detector model) throws Exception {
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            var detector = profile.detector(model);
            for (String condition : PrintedSample.CONDITIONS) {
                check(language, condition, profile.name(), detector);
            }
        }
    }
}

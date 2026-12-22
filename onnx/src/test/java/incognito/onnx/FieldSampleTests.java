package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class FieldSampleTests {
    private static final Path ROOT = Path.of("evaluation/fields");
    private static final String MANIFEST = "abc7e8cb4eb296810967bcb6f0e0cbe3fc14efc42fdb6b99f6f7ba6784bd0ff3";
    private static final boolean PAIRS = Boolean.getBoolean("incognito.ocr.pairs");
    private static final boolean REPORT = PAIRS || Boolean.getBoolean("incognito.ocr.report");
    private static final Sample PT = new Sample("portuguese", "phones/portuguese-phones", 48, 16, Map.of("PHONE", 32));
    private static final Sample EN = new Sample("english", "phones/english-phones", 48, 16, Map.of("PHONE", 32));
    private static final Sample ES = new Sample("spanish", "spanish/spanish-forms", 72, 24, Map.of(
            "PERSON", 19, "DOCUMENT", 12, "PASSPORT", 8, "PHONE", 15, "DATE_OF_BIRTH", 12, "ADDRESS", 8, "EMAIL", 8));
    static final List<String> DATASETS = List.of(PT.dataset(), EN.dataset(), ES.dataset());

    static List<Corpus.Example> rows() throws IOException {
        return Corpus.loadBracketed(ROOT, DATASETS);
    }

    @BeforeAll
    static void verifyManifest() throws Exception {
        var manifest = ROOT.resolve("SHA256SUMS");
        assertThat(OcrBatch.sha256(manifest)).isEqualTo(MANIFEST);
        for (String entry : Files.readAllLines(manifest)) {
            var parts = entry.split("  ", 2);
            assertThat(OcrBatch.sha256(ROOT.resolve(parts[1]))).as(parts[1]).isEqualTo(parts[0]);
        }
        if (REPORT) {
            System.out.printf("fields revision=%s java=%s arch=%s manifestSha256=%s%n",
                    System.getProperty("incognito.revision", "unrecorded"), System.getProperty("java.runtime.version"),
                    System.getProperty("os.arch"), MANIFEST);
        }
    }

    @Test
    void verifyInputs() throws IOException {
        for (var sample : List.of(PT, EN, ES)) {
            var rows = Corpus.loadBracketed(ROOT, List.of(sample.dataset()));
            assertThat(rows).hasSize(sample.size());
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(sample.controls());
            var counts = new TreeMap<String, Integer>();
            rows.forEach(row -> row.expected().forEach(span -> counts.merge(span.type(), 1, Integer::sum)));
            assertThat(counts).as(sample.dataset()).isEqualTo(sample.spans());
        }
    }

    @Test
    void rulesOnly() throws IOException {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        PT.check("PERFORMANCE", rules, 25, 83, 7, new ScoreLimits(25, 3, 3, 34));
        EN.check("PERFORMANCE", rules, 28, 48, 4, new ScoreLimits(28, 4, 3, 47));
    }

    @Test
    void spanish() throws IOException {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        ES.check("PERFORMANCE", rules, 11, 1133, 47, new ScoreLimits(9, 6, 0, 0));
        ES.check("PERFORMANCE+SPANISH", Detector.combine(rules, Detector.spanish()),
                78, 80, 4, new ScoreLimits(73, 5, 0, 0));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portuguese() throws Exception {
        var directory = Path.of(System.getProperty("incognito.ptbr.directory"));
        PT.reportModel(directory, "model_int8.onnx");
        try (var model = new PtBrDetector(directory)) {
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                PT.check(profile.name(), profile.detector(model), 28, 16, 4, new ScoreLimits(25, 15, 3, 48));
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws Exception {
        var directory = Path.of(System.getProperty("incognito.en.directory"));
        EN.reportModel(directory, "model_quantized.onnx");
        try (var model = new EnglishDetector(directory)) {
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                EN.check(profile.name(), profile.detector(model), 32, 0, 0, new ScoreLimits(31, 14, 8, 107));
            }
        }
    }

    private record Sample(String language, String dataset, int size, int controls, Map<String, Integer> spans) {
        void reportModel(Path directory, String weights) throws Exception {
            if (REPORT) {
                System.out.printf("fields %s weights=%s sha256=%s vocabSha256=%s%n", language, weights,
                        OcrBatch.sha256(directory.resolve(weights)), OcrBatch.sha256(directory.resolve("vocab.txt")));
            }
        }

        void check(String profile, Detector detector, int minCovered, int maxExposed, int maxIncomplete,
                ScoreLimits limits) throws IOException {
            var rows = Corpus.loadBracketed(ROOT, List.of(dataset));
            var scores = new Corpus.Scores();
            // A new success on another row must not compensate for losing a protected value.
            var openRows = openRows(profile);
            boolean guardValues = !language.equals("spanish") || profile.equals("PERFORMANCE+SPANISH");
            String openType = language.equals("spanish") ? "PERSON" : "PHONE";
            int incompleteWithHits = 0;
            for (var row : rows) {
                var hits = detector.detect(row.text());
                var mask = scores.add(row, hits, false);
                if (guardValues) {
                    var required = row.expected().stream()
                            .filter(hit -> !hit.type().equals(openType) || !openRows.contains(row.line()))
                            .toList();
                    assertThat(mask.fullyCovered()).as("%s %s known coverage", profile, row).containsAll(required);
                }
                if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                    incompleteWithHits++;
                }
                if (PAIRS) {
                    System.out.printf(Locale.ROOT, "fields pair %s %s %d covered=%s exposed=%d excess=%d alarm=%d exact=%s%n",
                            language, profile, row.line(), bits(row, mask.fullyCovered()), mask.exposedUnits(),
                            mask.excessUnits(), row.expected().isEmpty() && !hits.isEmpty() ? 1 : 0, bits(row, hits));
                }
            }
            String suite = "fields " + language + " " + profile;
            System.out.printf("%s rows=%d %s incompleteWithHits=%d%n", suite, rows.size(), scores, incompleteWithHits);
            scores.byType.forEach((type, result) -> System.out.printf("%s %s %s%n", suite, type, result));
            assertThat(rows).hasSize(size);
            assertThat(scores.controls).isEqualTo(controls);
            assertThat(scores.expected).isEqualTo(spans.values().stream().mapToInt(Integer::intValue).sum());
            assertThat(scores.full).as("%s full coverage", suite).isGreaterThanOrEqualTo(minCovered);
            assertThat(scores.exposedUnits).as("%s exposed units", suite).isLessThanOrEqualTo(maxExposed);
            assertThat(scores.leakedExamples).as("%s incomplete messages", suite).isLessThanOrEqualTo(maxIncomplete);
            limits.verify(suite, scores);
        }

        private Set<Integer> openRows(String profile) {
            boolean rules = profile.equals("PERFORMANCE");
            return switch (language) {
                case "portuguese" -> rules ? Set.of(10, 23, 32, 39, 43, 44, 46) : Set.of(10, 32, 39, 46);
                case "english" -> rules ? Set.of(14, 24, 33, 37) : Set.of();
                case "spanish" -> Set.of(17, 28, 45, 65);
                default -> throw new IllegalArgumentException(language);
            };
        }

        private static String bits(Corpus.Example row, Collection<Detector.Hit> matches) {
            return row.expected().stream().map(hit -> matches.contains(hit) ? "1" : "0").collect(Collectors.joining());
        }
    }
}

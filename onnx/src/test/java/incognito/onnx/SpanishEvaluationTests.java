package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishEvaluationTests {
    private static final Path ROOT = Path.of("evaluation/spanish");
    private static final List<String> COUNTRIES = List.of("ES", "MX", "AR", "CO", "CL", "PE", "UY", "EC");
    private static final int BLOCK = 12;
    // Protect the original 36 opt-in successes, 32 service fields and three regional additions.
    private static final Map<String, Set<Integer>> COVERED = Map.of(
            "ADDRESS", Set.of(6, 16, 27, 39, 51, 62, 78),
            "DATE_OF_BIRTH", Set.of(4, 19, 30, 41, 52, 59, 67, 75, 82, 91),
            "DOCUMENT", Set.of(1, 12, 15, 23, 28, 33, 38, 49, 59, 63, 69, 76, 87, 94),
            "EMAIL", Set.of(3, 12, 21, 25, 42, 48, 57, 60, 70, 81, 88, 96),
            "PASSPORT", Set.of(7, 19, 34, 44, 55, 67, 82, 93),
            "PERSON", Set.of(1, 7, 18, 38, 45, 49, 82, 93),
            "PHONE", Set.of(9, 18, 31, 36, 45, 47, 54, 66, 72, 79, 84, 90));

    static List<Corpus.Example> rows() throws IOException {
        return Corpus.loadBracketed(ROOT, List.of("spanish"));
    }

    @Test
    void verifiesReviewedInputs() throws Exception {
        var sums = Files.readAllLines(ROOT.resolve("SHA256SUMS"));
        assertThat(sums).hasSize(3);
        for (String file : List.of("spanish.txt", "spanish.md", "review.md")) {
            var digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(ROOT.resolve(file)));
            assertThat(sums).contains(HexFormat.of().formatHex(digest) + "  " + file);
        }
        var rows = rows();
        assertThat(rows).hasSize(BLOCK * COUNTRIES.size());
        var counts = new TreeMap<String, Integer>();
        rows.forEach(row -> row.expected().forEach(span -> counts.merge(span.type(), 1, Integer::sum)));
        assertThat(counts).isEqualTo(Map.of("PERSON", 25, "DOCUMENT", 14, "PASSPORT", 8, "PHONE", 13,
                "DATE_OF_BIRTH", 10, "ADDRESS", 8, "EMAIL", 12));
        for (int start = 0; start < rows.size(); start += BLOCK) {
            assertThat(rows.subList(start, start + BLOCK).stream().filter(row -> row.expected().isEmpty()))
                    .as(COUNTRIES.get(start / BLOCK)).hasSize(4);
        }
    }

    @Test
    void comparesTheSameMessagesWithAndWithoutTheSpanishRules() throws IOException {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        var combined = Detector.combine(rules, Detector.spanish());
        var before = new Report();
        var after = new Report();
        int checked = 0;
        for (var row : rows()) {
            var previous = before.add(row, rules.detect(row.text()));
            var current = after.add(row, combined.detect(row.text()));
            var original = row.expected().stream()
                    .filter(hit -> COVERED.get(hit.type()).contains(row.line())).toList();
            assertThat(current.fullyCovered()).as("%s known labels", row).containsAll(original);
            checked += original.size();
            assertThat(current.fullyCovered()).as("%s coverage", row).containsAll(previous.fullyCovered());
            assertThat(current.exposedUnits()).as("%s exposure", row).isLessThanOrEqualTo(previous.exposedUnits());
            assertThat(current.excessUnits()).as("%s excess", row).isLessThanOrEqualTo(previous.excessUnits());
        }
        before.print("performance");
        after.print("with-spanish");
        assertThat(checked).isEqualTo(71);
        new ScoreLimits(67, 7, 3, 36).verify("Spanish composition", after.total);
        assertThat(after.total.full).isGreaterThanOrEqualTo(71);
        assertThat(after.total.exposedUnits).isLessThanOrEqualTo(345);
        assertThat(after.total.leakedExamples).isLessThanOrEqualTo(18);
    }

    private static final class Report {
        private final Corpus.Scores total = new Corpus.Scores();
        private final Map<String, Corpus.Scores> byCountry = new TreeMap<>();
        private int incompleteWithHits;

        Corpus.Mask add(Corpus.Example row, List<Detector.Hit> hits) {
            String country = COUNTRIES.get((row.line() - 1) / BLOCK);
            byCountry.computeIfAbsent(country, ignored -> new Corpus.Scores()).add(row, hits, false);
            var mask = total.add(row, hits, Boolean.getBoolean("incognito.trace"));
            if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                incompleteWithHits++;
            }
            return mask;
        }

        void print(String name) {
            System.out.printf("spanish %s %s incompleteWithHits=%d%n", name, total, incompleteWithHits);
            if (Boolean.getBoolean("incognito.breakdown")) {
                total.byType.forEach((type, scores) -> System.out.printf("spanish %s %s %s%n", name, type, scores));
                byCountry.forEach((country, scores) -> System.out.printf("spanish %s %s %s%n", name, country, scores));
            }
        }
    }
}

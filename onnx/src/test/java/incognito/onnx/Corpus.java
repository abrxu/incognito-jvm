package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

final class Corpus {

    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Z0-9_]{0,47}");
    private static final Pattern MARK = Pattern.compile("⟦(" + TYPE.pattern() + "):([^⟦⟧]+)⟧");
    private static final Pattern BRACKETED = Pattern.compile("\\[(" + TYPE.pattern() + ")\\|([^\\[\\]]+)\\]");

    // Reserve the markup used by the baseline CLI and English conversation fixtures.
    private static final Pattern OTHER_MARKUP =
            Pattern.compile("\\[[A-Z][A-Z0-9_]*:|\\[\\[[A-Z][A-Z0-9_]*\\|");

    record Example(String dataset, int line, String text, List<Hit> expected) {
        @Override
        public String toString() {
            return dataset + ":" + line;
        }
    }

    static List<Example> load(Path root) throws IOException {
        return load(root, List.of("chat", "documents", "structured", "negatives"));
    }

    static List<Example> load(Path root, List<String> datasets) throws IOException {
        var examples = new ArrayList<Example>();
        for (String dataset : datasets) {
            int line = 0;
            for (String annotated : Files.readAllLines(root.resolve(dataset + ".txt"))) {
                examples.add(parse(dataset, ++line, annotated));
            }
        }
        return List.copyOf(examples);
    }

    static List<Example> loadBracketed(Path root, List<String> datasets) throws IOException {
        var examples = new ArrayList<Example>();
        for (String dataset : datasets) {
            int line = 0;
            for (String annotated : Files.readAllLines(root.resolve(dataset + ".txt"))) {
                examples.add(parseBracketed(dataset, ++line, annotated));
            }
        }
        return List.copyOf(examples);
    }

    static Example parse(String dataset, int line, String annotated) {
        if (OTHER_MARKUP.matcher(annotated).find()) {
            throw new IllegalArgumentException("Unsupported annotation format on line " + line);
        }
        return parse(dataset, line, annotated, MARK);
    }

    static Example parseBracketed(String dataset, int line, String annotated) {
        return parse(dataset, line, annotated, BRACKETED);
    }

    private static Example parse(String dataset, int line, String annotated, Pattern mark) {
        var matcher = mark.matcher(annotated);
        var input = new StringBuilder();
        var labels = new ArrayList<Hit>();
        int cursor = 0;
        while (matcher.find()) {
            input.append(annotated, cursor, matcher.start());
            int start = input.length();
            String value = matcher.group(2);
            if (space(value.codePointAt(0)) || space(value.codePointBefore(value.length()))) {
                throw new IllegalArgumentException("Padded corpus annotation on line " + line);
            }
            input.append(value);
            labels.add(new Hit(matcher.group(1), start, input.length()));
            cursor = matcher.end();
        }
        input.append(annotated, cursor, annotated.length());
        boolean stray = input.indexOf("⟦") >= 0 || input.indexOf("⟧") >= 0
                || mark == BRACKETED && (input.indexOf("[") >= 0 || input.indexOf("]") >= 0);
        if (input.codePoints().allMatch(Corpus::space) || stray) {
            throw new IllegalArgumentException("Malformed corpus annotation on line " + line);
        }
        return new Example(dataset, line, input.toString(), List.copyOf(labels));
    }

    private static boolean space(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    static class SpanScores {
        int exact;
        int predicted;
        int expected;
        int full;
        int partial;

        private String percent(long numerator, long denominator) {
            return denominator == 0 ? "-" : String.format(Locale.ROOT, "%.1f", 100.0 * numerator / denominator);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "TP=%d FP=%d FN=%d P=%s R=%s F1=%s covered=%d/%d (%s) partial=%d missed=%d",
                    exact, predicted - exact, expected - exact, percent(exact, predicted), percent(exact, expected),
                    percent(2L * exact, (long) predicted + expected), full, expected, percent(full, expected), partial,
                    expected - full - partial);
        }
    }

    record Mask(int labeledUnits, int exposedUnits, int excessUnits, Set<Hit> fullyCovered) {}

    static final class Scores extends SpanScores {
        final Map<String, SpanScores> byType = new TreeMap<>();
        int controls;
        int falseAlarms;
        int leakedExamples;
        long labeledUnits;
        long publicUnits;
        long exposedUnits;
        long excessUnits;

        Mask add(Example example, List<Hit> hits, boolean trace) {
            var coverage = new BitSet(example.text().length());
            for (var hit : hits) {
                if (hit.start() < 0 || hit.end() > example.text().length() || hit.start() >= hit.end()) {
                    throw new IllegalArgumentException("Invalid detection offset");
                }
                if (hit.type() == null || !TYPE.matcher(hit.type()).matches()) {
                    throw new IllegalArgumentException("Invalid detection type");
                }
                coverage.set(hit.start(), hit.end());
            }
            var unmatched = new HashSet<>(example.expected());
            for (var hit : hits) {
                var type = byType.computeIfAbsent(hit.type(), key -> new SpanScores());
                predicted++;
                type.predicted++;
                if (unmatched.remove(hit)) {
                    exact++;
                    type.exact++;
                }
            }
            if (example.expected().isEmpty()) {
                controls++;
                if (!hits.isEmpty()) {
                    falseAlarms++;
                }
            }
            // Coverage uses all predictions, including wrong types and adjacent fragments.
            var labeled = new BitSet(example.text().length());
            var fullyCovered = new HashSet<Hit>();
            for (var hit : example.expected()) {
                var type = byType.computeIfAbsent(hit.type(), key -> new SpanScores());
                expected++;
                type.expected++;
                labeled.set(hit.start(), hit.end());
                int covered = coverage.get(hit.start(), hit.end()).cardinality();
                if (covered == hit.end() - hit.start()) {
                    full++;
                    type.full++;
                    fullyCovered.add(hit);
                }
                else {
                    if (covered > 0) {
                        partial++;
                        type.partial++;
                    }
                    if (trace) {
                        System.out.printf("%s %s %s%n", example, hit.type(), covered == 0 ? "missed" : "partial");
                    }
                }
            }
            int units = labeled.cardinality();
            var excess = (BitSet) coverage.clone();
            excess.andNot(labeled);
            labeled.andNot(coverage);
            if (!labeled.isEmpty()) {
                leakedExamples++;
            }
            if (trace && (!unmatched.isEmpty() || hits.size() != example.expected().size())) {
                System.out.printf("%s expected=%s hits=%s uncovered=%s extra=%s%n",
                        example, example.expected(), hits, labeled, excess);
            }
            var mask = new Mask(units, labeled.cardinality(), excess.cardinality(), Set.copyOf(fullyCovered));
            labeledUnits += mask.labeledUnits();
            publicUnits += example.text().length() - mask.labeledUnits();
            exposedUnits += mask.exposedUnits();
            excessUnits += mask.excessUnits();
            return mask;
        }

        @Override
        public String toString() {
            return super.toString() + " incompleteRows=" + leakedExamples + " falseAlarms=" + falseAlarms + "/" + controls
                    + " exposedUnits=" + exposedUnits + "/" + labeledUnits + " excessUnits=" + excessUnits + "/" + publicUnits;
        }
    }
}

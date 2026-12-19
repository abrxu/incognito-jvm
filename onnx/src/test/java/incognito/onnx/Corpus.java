package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

final class Corpus {

    private static final Pattern MARK = Pattern.compile("⟦([A-Z][A-Z0-9_]*):([^⟦⟧]+)⟧");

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

    static Example parse(String dataset, int line, String annotated) {
        var matcher = MARK.matcher(annotated);
        var input = new StringBuilder();
        var labels = new ArrayList<Hit>();
        int cursor = 0;
        while (matcher.find()) {
            input.append(annotated, cursor, matcher.start());
            int start = input.length();
            input.append(matcher.group(2));
            labels.add(new Hit(matcher.group(1), start, input.length()));
            cursor = matcher.end();
        }
        input.append(annotated, cursor, annotated.length());
        if (input.isEmpty() || input.indexOf("⟦") >= 0 || input.indexOf("⟧") >= 0) {
            throw new IllegalArgumentException("Malformed corpus annotation on line " + line);
        }
        return new Example(dataset, line, input.toString(), List.copyOf(labels));
    }

    static final class Scores {
        int exact;
        int predicted;
        int expected;
        int full;
        int partial;
        int falseAlarms;
        int leakedExamples;

        void add(Example example, List<Hit> hits, boolean trace) {
            var coverage = new BitSet(example.text().length());
            var unmatched = new HashSet<>(example.expected());
            predicted += hits.size();
            expected += unmatched.size();
            for (var hit : hits) {
                if (hit.end() > example.text().length() || hit.start() >= hit.end()) {
                    throw new IllegalArgumentException("Invalid detection offset");
                }
                coverage.set(hit.start(), hit.end());
                if (unmatched.remove(hit)) {
                    exact++;
                }
            }
            if (example.expected().isEmpty() && !hits.isEmpty()) {
                falseAlarms++;
            }
            boolean leaked = false;
            for (var hit : example.expected()) {
                int covered = coverage.get(hit.start(), hit.end()).cardinality();
                if (covered == hit.end() - hit.start()) {
                    full++;
                }
                else {
                    leaked = true;
                    if (covered > 0) {
                        partial++;
                    }
                    if (trace) {
                        System.out.printf("%s %s %s%n", example, hit.type(), covered == 0 ? "missed" : "partial");
                    }
                }
            }
            if (leaked) {
                leakedExamples++;
            }
        }

        private String percent(int numerator, int denominator) {
            return denominator == 0 ? "-" : String.format(Locale.ROOT, "%.1f", 100.0 * numerator / denominator);
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "TP=%d FP=%d FN=%d P=%s R=%s F1=%s covered=%d/%d (%s) partial=%d missed=%d incompleteRows=%d falseAlarms=%d",
                    exact, predicted - exact, expected - exact, percent(exact, predicted), percent(exact, expected),
                    percent(2 * exact, predicted + expected), full, expected, percent(full, expected), partial,
                    expected - full - partial, leakedExamples, falseAlarms);
        }
    }
}

package incognito.onnx;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import incognito.DetectionProfile;
import incognito.Detector;

public final class CrossLanguageEvaluation {

    static final List<String> INPUTS = List.of("portuguese", "english", "mixed");

    record Result(String input, String detector, int rows, int controls, List<Integer> flaggedControlLines,
            int positiveRows, long excessUnits, long publicUnits, long exposedUnits, long labeledUnits,
            int exact, int covered, int expected, int predicted) {

        int controlsFlagged() {
            return flaggedControlLines.size();
        }

        String line() {
            return String.format("cross input=%s detector=%s rows=%d controls=%d controlsFlagged=%d flaggedLines=%s "
                            + "positiveRows=%d excessUnits=%d/%d exposedUnits=%d/%d exact=%d/%d covered=%d/%d predictions=%d",
                    input, detector, rows, controls, controlsFlagged(), flaggedControlLines, positiveRows,
                    excessUnits, publicUnits, exposedUnits, labeledUnits, exact, expected, covered, expected, predicted);
        }
    }

    public static void main(String[] args) {
        if (args.length != 3) {
            throw new IllegalArgumentException("Usage: CrossLanguageEvaluation <pt model directory> <en model directory> <dataset directory>");
        }
        try (var portuguese = new PtBrDetector(Path.of(args[0]));
                var english = new EnglishDetector(Path.of(args[1]))) {
            var results = evaluate(Path.of(args[2]), Map.of("balanced-pt", portuguese, "balanced-en", english));
            print(results, System.out);
        }
        catch (IOException | RuntimeException | LinkageError ex) {
            throw new IllegalStateException("Cross-language evaluation failed");
        }
    }

    static List<Result> evaluate(Path root, Map<String, Detector> models) throws IOException {
        var detectors = new LinkedHashMap<String, Detector>();
        detectors.put("rules", DetectionProfile.PERFORMANCE.detector(null));
        for (var name : List.of("balanced-pt", "balanced-en")) {
            if (models.containsKey(name)) {
                detectors.put(name, DetectionProfile.BALANCED.detector(models.get(name)));
            }
        }
        var results = new ArrayList<Result>();
        for (var input : INPUTS) {
            var rows = Corpus.load(root, List.of(input));
            detectors.forEach((name, detector) -> results.add(measure(input, name, detector, rows)));
        }
        return List.copyOf(results);
    }

    static Result measure(String input, String detector, Detector detect, List<Corpus.Example> rows) {
        var scores = new Corpus.Scores();
        var flagged = new ArrayList<Integer>();
        int positiveRows = 0;
        long excess = 0;
        long publicUnits = 0;
        for (var row : rows) {
            var hits = detect.detect(row.text());
            var mask = scores.add(row, hits, false);
            if (row.expected().isEmpty()) {
                if (!hits.isEmpty()) {
                    flagged.add(row.line());
                }
            }
            else {
                positiveRows++;
                excess += mask.excessUnits();
                publicUnits += row.text().length() - mask.labeledUnits();
            }
        }
        return new Result(input, detector, rows.size(), scores.controls, List.copyOf(flagged), positiveRows, excess,
                publicUnits, scores.exposedUnits, scores.labeledUnits, scores.exact, scores.full, scores.expected,
                scores.predicted);
    }

    static void print(List<Result> results, PrintStream output) {
        results.forEach(result -> output.println(result.line()));
    }
}

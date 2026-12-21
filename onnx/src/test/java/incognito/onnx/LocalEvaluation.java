package incognito.onnx;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import incognito.DetectionProfile;
import incognito.Detector;

public final class LocalEvaluation {

    private static final String DATASET = "local";

    public static void main(String[] args) {
        if (args.length != 3 || (!args[0].equals("pt") && !args[0].equals("en"))) {
            throw new IllegalArgumentException("Usage: LocalEvaluation pt|en <model directory> <labeled text file>");
        }

        List<Corpus.Example> examples;
        try {
            examples = load(Path.of(args[2]));
        }
        catch (IOException | RuntimeException ex) {
            throw new IllegalArgumentException("Cannot read a valid UTF-8 labeled dataset");
        }

        try (var model = args[0].equals("pt")
                ? new PtBrDetector(Path.of(args[1]))
                : new EnglishDetector(Path.of(args[1]))) {
            evaluate(model, examples, System.out);
        }
        catch (RuntimeException | LinkageError ex) {
            throw new IllegalStateException("Local evaluation failed");
        }
    }

    static List<Corpus.Example> load(Path path) throws IOException {
        var examples = new ArrayList<Corpus.Example>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            examples.add(Corpus.parse(DATASET, examples.size() + 1, line));
        }
        if (examples.isEmpty()) {
            throw new IllegalArgumentException("Empty dataset");
        }
        return List.copyOf(examples);
    }

    static void evaluate(Detector model, List<Corpus.Example> examples, PrintStream output) {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(model);
            var scores = new Corpus.Scores();
            int incompleteWithHits = 0;
            for (var example : examples) {
                var hits = detector.detect(example.text());
                var mask = scores.add(example, hits, false);
                if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                    incompleteWithHits++;
                }
            }
            output.printf("%s %s examples=%d controls=%d %s incompleteWithHits=%d%n",
                    DATASET, profile, examples.size(), scores.controls, scores, incompleteWithHits);
        }
    }
}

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
            if (line.isBlank()) {
                throw new IllegalArgumentException("Blank dataset row");
            }
            var row = Corpus.parse(DATASET, examples.size() + 1, line);
            for (var hit : row.expected()) {
                var value = row.text().substring(hit.start(), hit.end());
                if (value.isBlank() || !value.equals(value.strip())) {
                    throw new IllegalArgumentException("Invalid labeled span");
                }
            }
            examples.add(row);
        }
        if (examples.isEmpty()) {
            throw new IllegalArgumentException("Empty dataset");
        }
        return List.copyOf(examples);
    }

    static void evaluate(Detector model, List<Corpus.Example> examples, PrintStream output) {
        long controls = examples.stream().filter(example -> example.expected().isEmpty()).count();
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(model);
            var scores = new Corpus.Scores();
            for (var example : examples) {
                scores.add(example, detector.detect(example.text()), false);
            }
            output.printf("%s %s examples=%d controls=%d %s%n", DATASET, profile, examples.size(), controls, scores);
        }
    }
}

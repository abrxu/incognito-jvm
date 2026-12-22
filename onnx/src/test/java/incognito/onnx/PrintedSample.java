package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import incognito.DetectionProfile;
import incognito.Detector;

/** One fixed scorer for clean lines and both OCR readings, including historical core builds. */
final class PrintedSample {
    static final Path ROOT = Path.of("evaluation/scans");
    static final List<String> LANGUAGES = List.of("portuguese", "english", "spanish");
    static final List<String> CONDITIONS = List.of("clean", "clear", "reduced");
    private static final String MANIFEST = "407717bfcd0d5b662f314c95b46a5c87dd4771a8909350f8cd50fd9c30fd125e";
    private static final boolean PAIRS = Boolean.getBoolean("incognito.ocr.pairs");

    static void verifyInputs() throws Exception {
        verify("SHA256SUMS", MANIFEST);
        for (String file : List.of("SHA256SUMS", "SOURCE_SHA256SUMS")) {
            for (String entry : Files.readAllLines(ROOT.resolve(file))) {
                var parts = entry.split("  ", 2);
                verify(parts[1], parts[0]);
            }
        }
        if (PAIRS) {
            System.out.printf("scans revision=%s java=%s arch=%s manifestSha256=%s%n",
                    System.getProperty("incognito.revision", "unrecorded"), System.getProperty("java.runtime.version"),
                    System.getProperty("os.arch"), MANIFEST);
        }
    }

    private static void verify(String file, String expected) throws Exception {
        if (!OcrBatch.sha256(ROOT.resolve(file)).equals(expected)) {
            throw new IllegalStateException("Changed printed sample file " + file);
        }
    }

    static List<Corpus.Example> rows(String language, String condition) throws IOException {
        return condition.equals("clean") ? Corpus.loadBracketed(ROOT, List.of(language))
                : Corpus.load(ROOT, List.of(language + "-" + condition));
    }

    record Result(Corpus.Scores scores, Set<Integer> incomplete, Set<Integer> alarms) {}

    static Result score(String language, String condition, String profile, Detector detector) throws IOException {
        var scores = new Corpus.Scores();
        var incomplete = new HashSet<Integer>();
        var alarms = new HashSet<Integer>();
        int incompleteWithHits = 0;
        for (var row : rows(language, condition)) {
            var hits = detector.detect(row.text());
            var mask = scores.add(row, hits, false);
            boolean control = row.expected().isEmpty();
            if (row.expected().size() > 1) {
                throw new IllegalStateException("Expected at most one label on " + row);
            }
            if (mask.exposedUnits() > 0) {
                incomplete.add(row.line());
                if (!hits.isEmpty()) {
                    incompleteWithHits++;
                }
            }
            if (control && !hits.isEmpty()) {
                alarms.add(row.line());
            }
            if (PAIRS) {
                System.out.printf(Locale.ROOT, "scans pair %s %s %s %d %s covered=%d exact=%d exposed=%d excess=%d alarm=%d%n",
                        language, condition, profile, row.line(), control ? "CONTROL" : row.expected().getFirst().type(),
                        mask.fullyCovered().size(), !control && hits.contains(row.expected().getFirst()) ? 1 : 0,
                        mask.exposedUnits(), mask.excessUnits(), control && !hits.isEmpty() ? 1 : 0);
            }
        }
        if (scores.expected != 32 || scores.controls != 16) {
            throw new IllegalStateException("Unexpected printed sample size for " + language + " " + condition);
        }
        System.out.printf("scans %s %s %s %s incompleteWithHits=%d%n",
                language, condition, profile, scores, incompleteWithHits);
        return new Result(scores, incomplete, alarms);
    }

    // Run from the onnx module with the requested core classes first on the classpath.
    public static void main(String[] args) throws Exception {
        if (args.length != 2 && !(args.length == 3 && args[2].equals("--before-spanish"))) {
            throw new IllegalArgumentException("Expected PT_DIRECTORY EN_DIRECTORY [--before-spanish]");
        }
        verifyInputs();
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String language : LANGUAGES) {
            run(language, "PERFORMANCE", rules);
        }
        if (args.length == 2) {
            run("spanish", "PERFORMANCE+SPANISH", Detector.combine(rules, Detector.spanish()));
        }
        runModel("portuguese", Path.of(args[0]), "model_int8.onnx");
        runModel("english", Path.of(args[1]), "model_quantized.onnx");
    }

    static void reportModel(String language, Path directory, String weights) throws Exception {
        System.out.printf("scans %s weights=%s sha256=%s vocabSha256=%s%n", language, weights,
                OcrBatch.sha256(directory.resolve(weights)), OcrBatch.sha256(directory.resolve("vocab.txt")));
    }

    private static void runModel(String language, Path directory, String weights) throws Exception {
        reportModel(language, directory, weights);
        try (var model = language.equals("portuguese") ? new PtBrDetector(directory) : new EnglishDetector(directory)) {
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                run(language, profile.name(), profile.detector(model));
            }
        }
    }

    private static void run(String language, String profile, Detector detector) throws IOException {
        for (String condition : CONDITIONS) {
            score(language, condition, profile, detector);
        }
    }
}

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
enum PrintedSample {
    SCANS("evaluation/scans", "407717bfcd0d5b662f314c95b46a5c87dd4771a8909350f8cd50fd9c30fd125e"),
    RECHECK("evaluation/scans/recheck", "be94edea723b151476569eebea7727f00e700ebf803f9a56c52fd149e90f74b2"),
    TRANSFER("evaluation/scans/transfer", "379e570b09d1b6fde0a6edb71c621533f2511e7d16d45e6f54a3f1c60d6111cb", 20, 16),
    REPLICATION("evaluation/scans/replication", "8b63e816108b4a59657e5727da476db123d231365e5a416632791d4067eb0c72", 14, 10),
    FIELD("evaluation/scans/field", "17521e38e6ba97cc06fae9d193526fa0b7841977dae9bbe5abae6dbb6782d62f", 20, 16),
    SEALED("evaluation/scans/sealed", "4e86821c0757465b894567239cddb501da00954bc8bd681f382b4c575a2fbf51", 14, 10);

    final Path root;
    final int positives;
    final int controls;
    private final String prefix;
    private final String manifest;

    static final List<String> LANGUAGES = List.of("portuguese", "english", "spanish");
    static final List<String> CONDITIONS = List.of("clean", "clear", "reduced");
    private static final boolean PAIRS = Boolean.getBoolean("incognito.ocr.pairs");

    PrintedSample(String directory, String manifest) {
        this(directory, manifest, 32, 16);
    }

    PrintedSample(String directory, String manifest, int positives, int controls) {
        this.positives = positives;
        this.controls = controls;
        root = Path.of(directory);
        prefix = root.getFileName().toString();
        this.manifest = manifest;
    }

    void verifyInputs() throws Exception {
        verify("SHA256SUMS", manifest);
        for (String file : List.of("SHA256SUMS", "SOURCE_SHA256SUMS")) {
            for (String entry : Files.readAllLines(root.resolve(file))) {
                var parts = entry.split("  ", 2);
                verify(parts[1], parts[0]);
            }
        }
        if (PAIRS) {
            System.out.printf("%s revision=%s java=%s arch=%s manifestSha256=%s%n",
                    prefix, System.getProperty("incognito.revision", "unrecorded"), System.getProperty("java.runtime.version"),
                    System.getProperty("os.arch"), manifest);
        }
    }

    private void verify(String file, String expected) throws Exception {
        if (!OcrBatch.sha256(root.resolve(file)).equals(expected)) {
            throw new IllegalStateException("Changed printed sample file " + file);
        }
    }

    List<Corpus.Example> rows(String language, String condition) throws IOException {
        return condition.equals("clean") ? Corpus.loadBracketed(root, List.of(language))
                : Corpus.load(root, List.of(language + "-" + condition));
    }

    record Result(Corpus.Scores scores, Set<Integer> incomplete, Set<Integer> alarms) {}

    Result score(String language, String condition, String profile, Detector detector) throws IOException {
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
                System.out.printf(Locale.ROOT, "%s pair %s %s %s %d %s covered=%d exact=%d exposed=%d excess=%d alarm=%d%n",
                        prefix, language, condition, profile, row.line(), control ? "CONTROL" : row.expected().getFirst().type(),
                        mask.fullyCovered().size(), !control && hits.contains(row.expected().getFirst()) ? 1 : 0,
                        mask.exposedUnits(), mask.excessUnits(), control && !hits.isEmpty() ? 1 : 0);
            }
        }
        if (scores.expected != positives || scores.controls != controls) {
            throw new IllegalStateException("Unexpected printed sample size for " + language + " " + condition);
        }
        System.out.printf("%s %s %s %s %s incompleteWithHits=%d%n",
                prefix, language, condition, profile, scores, incompleteWithHits);
        return new Result(scores, incomplete, alarms);
    }

    // Run from the onnx module with the requested core classes first on the classpath.
    public static void main(String[] args) throws Exception {
        if (args.length != 2 && !(args.length == 3 && args[2].equals("--before-spanish"))) {
            throw new IllegalArgumentException("Expected PT_DIRECTORY EN_DIRECTORY [--before-spanish]");
        }
        var sample = valueOf(System.getProperty("incognito.ocr.sample",
                Boolean.getBoolean("incognito.ocr.recheck") ? "RECHECK" : "SCANS"));
        sample.verifyInputs();
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String language : LANGUAGES) {
            sample.run(language, "PERFORMANCE", rules);
        }
        if (args.length == 2) {
            sample.run("spanish", "PERFORMANCE+SPANISH", Detector.combine(rules, Detector.spanish()));
        }
        sample.runModel("portuguese", Path.of(args[0]), "model_int8.onnx");
        sample.runModel("english", Path.of(args[1]), "model_quantized.onnx");
        String directory = System.getProperty("incognito.es.directory");
        if (directory != null && args.length == 2) {
            var path = Path.of(directory);
            reportModel("spanish", path, "model_quantized.onnx", sample);
            try (var model = new SpanishDetector(path)) {
                sample.run("spanish", "BALANCED+SPANISH", spanishWithNames(model));
            }
        }
    }

    static Detector spanishWithNames(Detector model) {
        return Detector.combine(DetectionProfile.BALANCED.detector(model), Detector.spanish());
    }

    static void reportModel(String language, Path directory, String weights, PrintedSample... samples) throws Exception {
        var model = OcrBatch.sha256(directory.resolve(weights));
        var vocab = OcrBatch.sha256(directory.resolve("vocab.txt"));
        for (var sample : samples) {
            System.out.printf("%s %s weights=%s sha256=%s vocabSha256=%s%n",
                    sample.prefix, language, weights, model, vocab);
        }
    }

    private void runModel(String language, Path directory, String weights) throws Exception {
        reportModel(language, directory, weights, this);
        try (var model = language.equals("portuguese") ? new PtBrDetector(directory) : new EnglishDetector(directory)) {
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                run(language, profile.name(), profile.detector(model));
            }
        }
    }

    private void run(String language, String profile, Detector detector) throws IOException {
        for (String condition : CONDITIONS) {
            score(language, condition, profile, detector);
        }
    }
}

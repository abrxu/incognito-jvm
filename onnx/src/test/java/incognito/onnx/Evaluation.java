package incognito.onnx;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import incognito.Detector;
import incognito.DetectionProfile;

public final class Evaluation {

    public static void main(String[] args) throws Exception {
        var root = Path.of("onnx/src/test/resources/evaluation");
        var examples = Corpus.load(root);
        var holdout = Corpus.load(root, List.of("holdout"));
        var detectors = new LinkedHashMap<String, Detector>();
        detectors.put("BASELINE", Detector.baseline());
        boolean bench = Boolean.getBoolean("incognito.bench");
        if (bench) {
            Latency.memory("before model");
        }
        long start = System.nanoTime();
        try (var local = new PtBrDetector(Path.of(args[0]))) {
            if (bench) {
                System.out.printf("Model load %.1f ms%n", (System.nanoTime() - start) / 1e6);
                Latency.memory("after model");
            }
            detectors.put("PT_BR", local);
            for (var profile : DetectionProfile.values()) {
                detectors.put(profile.name(), profile.detector(local));
            }
            for (var entry : detectors.entrySet()) {
                evaluate(entry.getKey(), entry.getValue(), examples);
            }
            System.out.println("HELD OUT");
            for (var entry : detectors.entrySet()) {
                evaluate(entry.getKey(), entry.getValue(), holdout);
            }
            if (bench) {
                Latency.memory("after evaluation");
                for (var entry : detectors.entrySet()) {
                    Latency.measure(entry.getKey(), entry.getValue(), examples);
                }
                Latency.memory("after benchmark");
            }
        }
    }

    static void evaluate(String name, Detector detector, List<Corpus.Example> examples) {
        Map<String, Corpus.Scores> scores = new LinkedHashMap<>();
        var overall = new Corpus.Scores();
        System.out.println(name);
        for (var example : examples) {
            var hits = detector.detect(example.text());
            scores.computeIfAbsent(example.dataset(), key -> new Corpus.Scores()).add(example, hits, false);
            overall.add(example, hits, Boolean.getBoolean("incognito.trace"));
        }
        scores.forEach((dataset, score) -> System.out.println(dataset + " " + score));
        System.out.println("overall " + overall);
    }
}

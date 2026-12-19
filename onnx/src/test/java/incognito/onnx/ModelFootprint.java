package incognito.onnx;

import java.nio.file.Path;
import java.util.List;

import incognito.DetectionProfile;
import incognito.Detector;

public final class ModelFootprint {

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException("Expected English directory and optionally PT-BR directory");
        }
        var inputs = Corpus.load(Path.of("onnx/src/test/resources/bilingual"), List.of("english", "evasions-en"));
        Latency.memory("before models");
        long start = System.nanoTime();
        try (var english = new EnglishDetector(Path.of(args[0]))) {
            System.out.printf("English load %.1f ms%n", (System.nanoTime() - start) / 1e6);
            Latency.memory("after English model");
            Latency.measure("EN_BALANCED", DetectionProfile.BALANCED.detector(english), inputs);
            Latency.memory("after English benchmark");
            if (args.length == 2) {
                try (var portuguese = new PtBrDetector(Path.of(args[1]))) {
                    Latency.memory("after both models");
                    var both = DetectionProfile.BALANCED.detector(Detector.combine(portuguese, english));
                    Latency.measure("BOTH_ON_EN", both, inputs);
                    Latency.memory("after combined benchmark");
                }
            }
        }
    }
}

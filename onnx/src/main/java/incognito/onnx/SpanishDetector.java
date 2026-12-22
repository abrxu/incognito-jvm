package incognito.onnx;

import java.nio.file.Path;
import java.util.List;

/**
 * Opt-in person recognition for Spanish text. Includes the baseline detector.
 * Combine with {@code Detector.spanish()} for regional rules.
 */
public final class SpanishDetector extends WordPieceDetector {

    private static final List<String> TYPES = List.of("PERSON");

    public SpanishDetector(Path directory) {
        this(directory, 1);
    }

    public SpanishDetector(Path directory, int maxConcurrentInferences) {
        this(directory, new InferenceLimits(maxConcurrentInferences));
    }

    public SpanishDetector(Path directory, InferenceLimits limits) {
        this(directory, limits, InferenceObserver.NOOP);
    }

    public SpanishDetector(Path directory, InferenceLimits limits, InferenceObserver observer) {
        super(directory, "model_quantized.onnx",
                "c1e38f192565ee7c97726d6d2e11862aed357bc4317dfee0fced12abd9f47584",
                "921e1348c7be913755c3f58aeddba4c8a43de3555beec3f1c720da35d75599a6",
                TYPES, true, limits, observer);
    }

    @Override
    List<Hit> predictions(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return people(pieces, logits);
    }

    static List<Hit> people(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        // Select the winning label across all nine BETO scores before mapping to O/B/I.
        return decode(pieces, logits, TYPES, 9, label -> switch (label) {
            case 3 -> 1; // B-PER
            case 7 -> 2; // I-PER
            default -> 0;
        });
    }
}

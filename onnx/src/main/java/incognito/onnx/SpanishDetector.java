package incognito.onnx;

import java.nio.file.Path;
import java.util.List;

/**
 * Opt-in person recognition for Spanish text. Includes the baseline detector.
 * Combine with {@code Detector.spanish()} for regional rules.
 */
public final class SpanishDetector extends WordPieceDetector {

    // The pinned multilingual checkpoint emits O followed by four B/I pairs.
    private static final List<String> TYPES = List.of("DATE", "PERSON", "ORGANIZATION", "LOCATION");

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
                "fe0fda7c425b48c516fc8f160d594c8022a0808447475c1a7c6d6479763f310c",
                "1213fdd405d295768b0d41d8214062f2f278f0e3acff6af67d8fd47360d2be0f",
                TYPES, true, limits, observer);
    }

    @Override
    List<Hit> predictions(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return people(pieces, logits);
    }

    static List<Hit> people(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, TYPES).stream().filter(hit -> hit.type().equals("PERSON")).toList();
    }
}

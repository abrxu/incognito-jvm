package incognito.onnx;

import java.nio.file.Path;
import java.util.List;

public final class PtBrDetector extends WordPieceDetector {

    private static final List<String> TYPES = List.of(
            "PERSON", "CPF", "CNPJ", "RG", "PHONE", "EMAIL", "ADDRESS", "CEP", "DATE_OF_BIRTH");

    public PtBrDetector(Path directory) {
        this(directory, 1);
    }

    public PtBrDetector(Path directory, int maxConcurrentInferences) {
        this(directory, new InferenceLimits(maxConcurrentInferences));
    }

    public PtBrDetector(Path directory, InferenceLimits limits) {
        this(directory, limits, InferenceObserver.NOOP);
    }

    public PtBrDetector(Path directory, InferenceLimits limits, InferenceObserver observer) {
        super(directory, "model_int8.onnx",
                "69c28584c67a0e5018f85ca734aa272cc38e26b5dd0d33fffa28059299f21707",
                "70ddf90720a1275fe66be7c9122ec5fc6163e769d3335e08b28e5af0abf71b63",
                TYPES, true, limits, observer);
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, TYPES);
    }
}

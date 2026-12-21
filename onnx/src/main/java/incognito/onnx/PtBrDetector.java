package incognito.onnx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class PtBrDetector extends WordPieceDetector {

    private static final List<String> TYPES = List.of(
            "PERSON", "CPF", "CNPJ", "RG", "PHONE", "EMAIL", "ADDRESS", "CEP", "DATE_OF_BIRTH");

    // A lowercase homograph alone can also indicate a place or brand. Look for a
    // past-tense ending or a direct address, then check the classifier's runner-up.
    private static final Pattern REPEATED = Pattern.compile(
            "\\A(\\p{Lu}\\p{Ll}{2,22})(?:\\h{1,4}(\\p{Ll}{2,18}(?:ou|eu|iu))\\b"
                    + "|,\\h{1,4}(?:(?:a|o)\\h{1,4})?(?:você|tu|seu|sua|teu|tua)\\b)"
                    + "[^.!?\\r\\n]{0,120}?\\b(?<!\\p{Pd})(?=\\p{Ll}{3,23}\\b)(?iu:(\\1))\\b(?!\\p{Pd})",
            Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern COLOR_CHOICE = Pattern.compile("\\h{1,4}(?:a\\h{1,4})?cor\\h{1,4}");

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

    @Override
    List<Hit> refineLeadingName(String text, CasedWordPiece.Piece first, float[] scores, List<Hit> hits) {
        if (first.start() != 0 || (!hits.isEmpty() && hits.getFirst().start() < first.end())) {
            return hits;
        }
        if (!isRepeatedName(text, first.end(), scores)) {
            return hits;
        }
        var result = new ArrayList<Hit>(hits.size() + 1);
        result.add(new Hit("PERSON", 0, first.end()));
        result.addAll(hits);
        return result;
    }

    static boolean isRepeatedName(String text, int end, float[] scores) {
        // The pinned PT model uses label 0 for O and 1 for B-PERSON. A logit
        // difference gives log odds without allocating softmax probabilities.
        double gap = scores[0] - scores[1];
        if (scores[0] <= scores[1] || gap > Math.log(100)) {
            return false;
        }
        for (int i = 2; i < scores.length; i++) {
            if (scores[i] >= scores[1]) {
                return false;
            }
        }
        var subject = REPEATED.matcher(text);
        if (!subject.lookingAt() || subject.end(1) != end) {
            return false;
        }
        // A city can also choose a mayor or a venue. For choice verbs, only
        // accept an explicit color label immediately before the repeated word.
        var verb = subject.group(2);
        if (verb == null) {
            return true;
        }
        if (verb.equals("escolheu") || verb.equals("preferiu") || verb.equals("selecionou")) {
            return COLOR_CHOICE.matcher(text).region(subject.end(2), subject.start(3)).matches();
        }
        return gap <= Math.log(10);
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, TYPES);
    }
}

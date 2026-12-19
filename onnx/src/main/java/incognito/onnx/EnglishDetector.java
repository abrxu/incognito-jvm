package incognito.onnx;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

public final class EnglishDetector extends WordPieceDetector {

    private static final List<String> TYPES = List.of(
            "PERSON", "EMAIL", "PHONE", "SSN", "CREDIT_CARD", "IP_ADDRESS", "PASSPORT", "DRIVER_LICENSE",
            "API_KEY", "IBAN", "ADDRESS", "DOCUMENT", "DATE_OF_BIRTH", "USERNAME", "PASSWORD");

    private static final Pattern ADDRESS_CUE = Pattern.compile(
            "(?i)\\b(?:address|street|road|houses?|apartments?|apts?|unit|units(?=\\h+\\d)|suites?|floors?|flats?|zip|postcode"
                    + "|(?:lives?\\h+at|(?:deliver|mail)\\h+to|(?:room|dorm|office|building|delivery\\h+location)"
                    + "(?:\\h+(?:number|code))?(?:\\h+is)?)[\\h:]+http)\\b");
    private static final Pattern HTTP_STATUS = Pattern.compile(
            "\\b(HTTP)\\h+([1-5]\\d{2})(?=[.!?](?:\\s|$)|$)");
    private static final List<Pattern> COUNTS_AND_STATUS = List.of(
            Pattern.compile("(?i)\\bqueue\\h+(?:shows|has|contains)\\h+(\\d{1,3})\\h+(?-i:jobs?)(?=\\h+and\\b|[.!?]?$)"),
            Pattern.compile("(?i)\\b(?:http(?: status)?|(?:failed with|returned|received) status)"
                    + "(?: code)?(?: is|[:=])?\\h+([1-5]\\d{2})(?=\\h+(?:after|before|during|while)\\b|[.!?](?:\\s|$)|$)"),
            Pattern.compile("(?i)\\b(?:and|have|has|are|with)\\h+(\\d{1,3})\\h+(?-i:pending|remaining|available|left)[.!?]?$"),
            Pattern.compile("(?i)\\b(?:serves?|feeds?|(?:recipe|ingredients?|servings?)\\b[^\\r\\n]{0,120}\\bfor)"
                    + "\\h+(\\d{1,3})\\h+(?-i:people|guests|portions|servings|muffins|cookies|cupcakes|pancakes)[.!?]?$"));

    public EnglishDetector(Path directory) {
        this(directory, 1);
    }

    public EnglishDetector(Path directory, int maxConcurrentInferences) {
        this(directory, new InferenceLimits(maxConcurrentInferences));
    }

    public EnglishDetector(Path directory, InferenceLimits limits) {
        this(directory, limits, InferenceObserver.NOOP);
    }

    public EnglishDetector(Path directory, InferenceLimits limits, InferenceObserver observer) {
        super(directory, "model_quantized.onnx",
                "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02",
                "d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac",
                TYPES, false, limits, observer);
    }

    @Override
    List<Hit> filter(String text, List<Hit> hits) {
        return isCountOrStatus(text, hits) ? List.of() : hits;
    }

    static boolean isCountOrStatus(String text, List<Hit> hits) {
        if (hits.size() == 1) {
            return isCountOrStatus(text, hits.getFirst());
        }
        if (hits.size() != 2 || ADDRESS_CUE.matcher(text).find()) {
            return false;
        }
        var status = HTTP_STATUS.matcher(text);
        return status.find(hits.getFirst().start())
                && hits.getFirst().equals(new Hit("ADDRESS", status.start(1), status.end(1)))
                && hits.getLast().equals(new Hit("ADDRESS", status.start(2), status.end(2)));
    }

    static boolean isCountOrStatus(String text, Hit hit) {
        if (!hit.type().equals("ADDRESS") || ADDRESS_CUE.matcher(text).find()) {
            return false;
        }
        // The English model can label the entire HTTP status or just its digits.
        if (hit.end() - hit.start() > 3) {
            var status = HTTP_STATUS.matcher(text);
            return status.find(hit.start()) && status.start() == hit.start() && status.end() == hit.end();
        }
        for (var pattern : COUNTS_AND_STATUS) {
            var match = pattern.matcher(text);
            while (match.find() && match.start(1) <= hit.start()) {
                if (match.start(1) == hit.start() && match.end(1) == hit.end()) {
                    return true;
                }
            }
        }
        return false;
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, TYPES);
    }
}

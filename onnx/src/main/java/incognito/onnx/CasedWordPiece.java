package incognito.onnx;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class CasedWordPiece {

    record Piece(int id, int start, int end) {}

    private static final Pattern WORD = Pattern.compile(
            "[\\p{P}\\p{IsHan}!-/:-@\\[-`{-~]|[^\\p{P}\\p{IsHan}!-/:-@\\[-`{-~\\s\\p{Z}]+");

    private final Map<String, Integer> initial = new HashMap<>();
    private final Map<String, Integer> continuation = new HashMap<>();
    private final int maxPieceLength;

    CasedWordPiece(List<String> vocabulary) {
        int longest = 0;
        for (int i = 0; i < vocabulary.size(); i++) {
            String piece = vocabulary.get(i);
            if (piece.startsWith("##")) {
                piece = piece.substring(2);
                continuation.put(piece, i);
            }
            else {
                initial.put(piece, i);
            }
            longest = Math.max(longest, piece.length());
        }
        maxPieceLength = longest;
    }

    int special(String token) {
        var id = initial.get(token);
        if (id == null) {
            throw new IllegalArgumentException("Missing vocabulary token " + token);
        }
        return id;
    }

    List<Piece> encode(String text) {
        var result = new ArrayList<Piece>();
        var matcher = WORD.matcher(text);
        while (matcher.find()) {
            if (text.codePointCount(matcher.start(), matcher.end()) > 100) {
                throw new IllegalArgumentException("Word exceeds model limit");
            }
            int previous = result.size();
            int offset = matcher.start();
            while (offset < matcher.end()) {
                var ids = offset == matcher.start() ? initial : continuation;
                // Skip impossible prefixes without cutting a surrogate pair.
                int end = offset + Math.min(maxPieceLength, matcher.end() - offset);
                if (end > offset && end < matcher.end()
                        && Character.isSurrogatePair(text.charAt(end - 1), text.charAt(end))) {
                    end--;
                }
                Integer id = null;
                while (end > offset) {
                    id = ids.get(text.substring(offset, end));
                    if (id != null) {
                        break;
                    }
                    end = text.offsetByCodePoints(end, -1);
                }
                if (id == null) {
                    result.subList(previous, result.size()).clear();
                    result.add(new Piece(special("[UNK]"), matcher.start(), matcher.end()));
                    break;
                }
                result.add(new Piece(id, matcher.start(), matcher.end()));
                offset = end;
            }
            if (result.size() > 510) {
                throw new IllegalArgumentException("Input exceeds model limit");
            }
        }
        return result;
    }
}

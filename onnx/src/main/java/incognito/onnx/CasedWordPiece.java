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

    private final Map<String, Integer> ids = new HashMap<>();

    CasedWordPiece(List<String> vocabulary) {
        for (int i = 0; i < vocabulary.size(); i++) {
            ids.put(vocabulary.get(i), i);
        }
    }

    List<Piece> encode(String text) {
        var result = new ArrayList<Piece>();
        var matcher = WORD.matcher(text);
        while (matcher.find()) {
            var word = matcher.group();
            if (word.codePointCount(0, word.length()) > 100) {
                throw new IllegalArgumentException("Word exceeds model limit");
            }
            int previous = result.size();
            int offset = 0;
            while (offset < word.length()) {
                int end = word.length();
                Integer id = null;
                while (end > offset) {
                    id = ids.get((offset == 0 ? "" : "##") + word.substring(offset, end));
                    if (id != null) {
                        break;
                    }
                    end = word.offsetByCodePoints(end, -1);
                }
                if (id == null) {
                    result.subList(previous, result.size()).clear();
                    result.add(new Piece(100, matcher.start(), matcher.end()));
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

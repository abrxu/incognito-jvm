package incognito.boot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class WordPieceCounter {

    private final Set<String> initial = new HashSet<>();
    private final Set<String> continuation = new HashSet<>();

    WordPieceCounter(Path vocabulary) throws IOException {
        for (var entry : Files.readAllLines(vocabulary)) {
            if (entry.startsWith("##")) {
                continuation.add(entry.substring(2));
            }
            else {
                initial.add(entry);
            }
        }
    }

    int count(String text) {
        int pieces = 0;
        for (var word : words(text)) {
            pieces += piecesIn(word);
        }
        return pieces;
    }

    String fill(String sentence, String closing, int pieces) {
        int available = pieces - count(closing);
        var body = new StringBuilder();
        while (count(body + sentence) <= available) {
            body.append(sentence);
        }
        var padding = ". ".repeat(available - count(body.toString()));
        var text = body + padding + closing;
        if (count(text) != pieces) {
            throw new IllegalStateException("Expected " + pieces + " WordPieces but counted " + count(text));
        }
        return text;
    }

    private int piecesIn(String word) {
        int pieces = 0;
        int offset = 0;
        while (offset < word.length()) {
            var vocabulary = offset == 0 ? initial : continuation;
            int end = word.length();
            while (end > offset && !vocabulary.contains(word.substring(offset, end))) {
                end--;
            }
            if (end == offset) {
                return 1;
            }
            pieces++;
            offset = end;
        }
        return pieces;
    }

    private static List<String> words(String text) {
        var words = new ArrayList<String>();
        var current = new StringBuilder();
        for (int index = 0; index < text.length(); ) {
            int codePoint = text.codePointAt(index);
            index += Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                flush(current, words);
            }
            else if (standsAlone(codePoint)) {
                flush(current, words);
                words.add(new String(Character.toChars(codePoint)));
            }
            else {
                current.appendCodePoint(codePoint);
            }
        }
        flush(current, words);
        return words;
    }

    private static void flush(StringBuilder current, List<String> words) {
        if (!current.isEmpty()) {
            words.add(current.toString());
            current.setLength(0);
        }
    }

    private static boolean standsAlone(int codePoint) {
        return (codePoint >= 33 && codePoint <= 47) || (codePoint >= 58 && codePoint <= 64)
                || (codePoint >= 91 && codePoint <= 96) || (codePoint >= 123 && codePoint <= 126)
                || Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN
                || switch (Character.getType(codePoint)) {
                    case Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
                            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION,
                            Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true;
                    default -> false;
                };
    }
}

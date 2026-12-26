package incognito;

import java.util.HexFormat;

/** One grammar for reserved input, restoration, bindings and history replay. */
final class TokenScanner {
    // <[A-Z][A-Z0-9_]{0,47}:[0-9a-f]{32}>
    private static final int MAX_LABEL = 48;
    private static final int HEX_LENGTH = 32;

    private final String text;
    private int start;
    private int end;

    TokenScanner(String text) {
        this.text = text;
    }

    static boolean validLabel(String label) {
        return label != null && !label.isEmpty() && label.length() <= MAX_LABEL
                && labelEnd(label, 0) == label.length();
    }

    private static int labelEnd(String text, int from) {
        char first = text.charAt(from);
        if (first < 'A' || first > 'Z') {
            return from;
        }
        int i = from + 1;
        while (i < text.length() && i - from < MAX_LABEL) {
            char c = text.charAt(i);
            if (c != '_' && (c < 'A' || c > 'Z') && (c < '0' || c > '9')) {
                break;
            }
            i++;
        }
        return i;
    }

    static boolean matches(String text) {
        return text.startsWith("<") && tokenEnd(text, 0) == text.length();
    }

    static boolean contains(String text) {
        return new TokenScanner(text).find();
    }

    boolean find() {
        for (int i = text.indexOf('<', end); i >= 0; i = text.indexOf('<', i + 1)) {
            int next = tokenEnd(text, i);
            if (next >= 0) {
                start = i;
                end = next;
                return true;
            }
        }
        return false;
    }

    // The opening '<' is already known. Bound each attempt, including malformed prefixes.
    private static int tokenEnd(String text, int start) {
        if (text.length() - start < HEX_LENGTH + 4) {
            return -1;
        }
        int colon = labelEnd(text, start + 1);
        if (colon == start + 1 || text.length() - colon < HEX_LENGTH + 2 || text.charAt(colon) != ':') {
            return -1;
        }
        int close = colon + 1 + HEX_LENGTH;
        if (text.charAt(close) != '>') {
            return -1;
        }
        for (int i = colon + 1; i < close; i++) {
            char c = text.charAt(i);
            if (!HexFormat.isHexDigit(c) || c >= 'A' && c <= 'F') {
                return -1;
            }
        }
        return close + 1;
    }

    int start() {
        return start;
    }

    int end() {
        return end;
    }

    String token() {
        return text.substring(start, end);
    }
}

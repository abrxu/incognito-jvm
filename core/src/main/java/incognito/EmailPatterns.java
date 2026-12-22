package incognito;

import java.util.regex.Pattern;

final class EmailPatterns {
    static final String LOCAL = "[\\p{L}\\p{M}0-9._%+'’-]";
    // Skip opening quotes outside the captured address and never retry every suffix of a'b'c...
    static final String START = "(?<!" + LOCAL + ")['’]*+";
    static final Pattern PLAIN = Pattern.compile(START + "(" + LOCAL + "++@[\\p{L}\\p{M}0-9.-]+[.][\\p{L}\\p{M}]{2,})");


    private static final String SPACE = "\\h{0,8}";
    static final String AT = separator("@", "at|arroba");
    static final String DOT = "(?:\\.|\\h{1,8}\\.\\h{0,8}|" + separator("", "dot|ponto") + ")";

    private EmailPatterns() {}

    private static String separator(String symbol, String words) {
        String word = "(?:" + words + ")";
        return "(?:" + SPACE + "(?:" + (symbol.isEmpty() ? "" : symbol + "|") + "\\[" + SPACE + word + SPACE + "\\]|\\(" + SPACE + word + SPACE
                + "\\)|\\{" + SPACE + word + SPACE + "\\})" + SPACE + "|\\h{1,8}" + word + "\\h{1,8})";
    }
}

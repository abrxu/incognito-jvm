package incognito;

import java.util.regex.Pattern;

final class EmailPatterns {
    static final String LOCAL = "[\\p{L}\\p{M}0-9._%+'’-]";
    // Skip opening quotes outside the captured address and never retry every suffix of a'b'c...
    static final String START = "(?<!" + LOCAL + ")['’]*+";
    static final Pattern PLAIN = Pattern.compile(START + "(" + LOCAL + "++@[\\p{L}\\p{M}0-9.-]+[.][\\p{L}\\p{M}]{2,})");

    private static final String SPELLED_LOCAL = "[\\p{L}0-9](?:\\h{1,3}[\\p{L}0-9]){2,31}";
    private static final String DOMAIN = "[\\p{L}\\p{M}0-9-]{1,63}";
    private static final String SPACE = "\\h{0,8}";
    private static final String AT = separator("@", "at|arroba");
    private static final String DOT = "(?:\\.|\\h{1,8}\\.\\h{0,8}|" + separator("", "dot|ponto") + ")";

    private static final String MAILBOX = "(?:" + SPELLED_LOCAL + "|" + LOCAL + "{1,64}+)"
            + "(?:" + DOT + LOCAL + "{1,64}+){0,5}";
    private static final String HOST = DOMAIN + "(?:" + DOT + DOMAIN + "){0,8}"
            + DOT + "[\\p{L}\\p{M}]{2,24}(?![\\p{L}\\p{M}0-9-])";
    static final Pattern OBFUSCATED = Pattern.compile("(?iu)" + START + "(" + MAILBOX + ")(" + AT + ")(" + HOST + ")");

    // Adjacent fields need the same complete format without any additional capturing groups.
    static final String VALUE = "(?iu:" + MAILBOX + AT + HOST + ")";

    private EmailPatterns() {}

    private static String separator(String symbol, String words) {
        String word = "(?:" + words + ")";
        return "(?:" + SPACE + "(?:" + (symbol.isEmpty() ? "" : symbol + "|") + "\\[" + SPACE + word + SPACE + "\\]|\\(" + SPACE + word + SPACE
                + "\\)|\\{" + SPACE + word + SPACE + "\\})" + SPACE + "|\\h{1,8}" + word + "\\h{1,8})";
    }
}

package incognito;

import java.util.regex.Pattern;

final class EmailPatterns {
    static final String LOCAL = "[\\p{L}\\p{M}0-9._%+'’-]";
    // Skip opening quotes outside the captured address and never retry every suffix of a'b'c...
    static final String START = "(?<!" + LOCAL + ")['’]*+";
    static final String ADDRESS = LOCAL + "++@[\\p{L}\\p{M}0-9.-]+[.][\\p{L}\\p{M}]{2,}";
    static final Pattern PLAIN = Pattern.compile(START + "(" + ADDRESS + ")");

    private EmailPatterns() {}
}

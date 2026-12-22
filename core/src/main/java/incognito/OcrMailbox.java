package incognito;

import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

/** Preserve observed mailbox spans when OCR loses a separator. Never reconstruct the missing text. */
final class OcrMailbox {
    // Start at a field boundary. URL parameters and flags such as --email can hold public values.
    private static final String START = "(?iu)(?<![^\\h\\v,;|\\[(])";
    private static final String LABEL = "(?:e[- ]?mail(?:\\h{1,4}address)?"
            + "|(?:endere[çc]o|correio)\\h{1,4}eletr[oô]nico)(?:\\h{1,4}(?:para|to|is|é))?";
    private static final String DELIVERY = "(?:(?:reply|send|write|forward)\\h{1,4}to"
            + "|(?:envi(?:e|ar)|mande|escreva|responda)\\h{1,4}(?:a|para))";
    private static final String GAP = "(?:\\h{0,4}[:=]\\h{0,4}|\\h{1,4})['‘\"“]?";
    // A final word such as "com" or "test" can be prose. Require a field or sentence ending.
    private static final String END = "(?=\\h{0,4}(?:\\z|\\R|[,;|)\\]}>\"'’”]|[.?!](?=\\s|\\z)))";
    private static final String SUFFIX = "(?:(?:com|org|edu|gov|net)(?:\\.br)?|mil|info|biz|io|dev|app|test)";

    // Only one host label. Extending a complete name@host.tld would change its restoration permission.
    private static final Pattern SPLIT = Pattern.compile(START + "(?:" + LABEL + "|" + DELIVERY + ")" + GAP
            + "(" + EmailPatterns.LOCAL + "{1,64}+@[\\p{L}0-9][\\p{L}\\p{M}0-9-]{0,62}+(?<!-)"
            + "\\h{1,3}+" + SUFFIX + ")" + END);

    // Without '@', require an explicit mailbox cue and a character that distinguishes
    // the token from an ordinary host name. Bare domains stay visible.
    private static final Pattern LABELED = Pattern.compile(START + LABEL + GAP
            + "([\\p{L}0-9][\\p{L}\\p{M}0-9.-]{0,61}+[+_][\\p{L}0-9][\\p{L}\\p{M}0-9.-]{2,62}\\."
            + SUFFIX + ")" + END);

    private OcrMailbox() {}

    static void collect(String text, List<Hit> hits) {
        if (text.indexOf('@') >= 0) {
            collect(SPLIT, text, hits);
        }
        if (text.indexOf('+') >= 0 || text.indexOf('_') >= 0) {
            collect(LABELED, text, hits);
        }
    }

    private static void collect(Pattern pattern, String text, List<Hit> hits) {
        var matches = pattern.matcher(text);
        while (matches.find()) {
            hits.add(new Hit("EMAIL", matches.start(1), matches.end(1)));
        }
    }
}

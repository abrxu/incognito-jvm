package incognito;

import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

/** Preserve observed mailbox spans when OCR loses a separator. Never reconstruct the missing text. */
final class OcrMailbox {
    // A final word such as "com" or "test" can be prose. Require a field or sentence ending.
    private static final String END = "(?=\\h{0,4}(?:\\z|\\R|[,;!?|)\\]}>\"’”]|\\.(?![\\p{L}\\p{N}])))";
    private static final String SUFFIX = "(?:(?:com|org|edu|gov|net)(?:\\.br)?|mil|info|biz|io|dev|app|test)";
    private static final String HOST_PART = "[\\p{L}0-9][\\p{L}\\p{M}0-9-]{0,62}+(?<!-)";
    private static final Pattern COMPLETE = Pattern.compile("(?iu)\\.(?:" + SUFFIX + "|[a-z]{2})\\z");
    private static final Pattern SPLIT = Pattern.compile("(?iu)" + EmailPatterns.START + "("
            + EmailPatterns.LOCAL + "{1,64}+@(" + HOST_PART + "(?:\\." + HOST_PART + "){0,7}+)"
            + "\\h{1,3}+" + SUFFIX + ")" + END);

    // Without '@', require an explicit mailbox cue and a character that distinguishes
    // the token from an ordinary host name. Bare domains stay visible.
    private static final String LABEL = "(?:e[- ]?mail(?:\\h{1,4}(?:address|para|to|is|é))?"
            + "|(?:endere[çc]o|correio)\\h{1,4}eletr[oô]nico)";
    private static final Pattern LABELED = Pattern.compile("(?iu)\\b" + LABEL
            + "(?:\\h{0,4}[:=]\\h{0,4}|\\h{1,4})([\\p{L}0-9][\\p{L}\\p{M}0-9.-]{0,61}+"
            + "[+_][\\p{L}0-9][\\p{L}\\p{M}0-9.-]{2,62}\\." + SUFFIX + ")" + END);

    private OcrMailbox() {}

    static void collect(String text, List<Hit> hits) {
        if (text.indexOf('@') >= 0) {
            var split = SPLIT.matcher(text);
            while (split.find()) {
                if (!COMPLETE.matcher(split.group(2)).find()) {
                    hits.add(new Hit("EMAIL", split.start(1), split.end(1)));
                }
            }
        }
        if (text.indexOf('+') >= 0 || text.indexOf('_') >= 0) {
            var labeled = LABELED.matcher(text);
            while (labeled.find()) {
                hits.add(new Hit("EMAIL", labeled.start(1), labeled.end(1)));
            }
        }
    }
}

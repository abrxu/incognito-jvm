package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

/** Preserve observed mailbox spans when OCR loses a separator. Never reconstruct the missing text. */
final class OcrMailbox {
    // Start at a field boundary. URL parameters and flags such as --email can hold public values.
    private static final String START = "(?iu)(?<![^\\h\\v,;|\\[(])";
    private static final String LABEL = "(?:e[- ]?mail(?:\\h{1,4}address)?"
            + "|(?:endere[çc]o|correio)\\h{1,4}eletr[oô]nico)(?:\\h{1,4}(?:para|to|for|is|é|a))?";
    // A short object can separate the delivery verb from the destination.
    private static final String OBJECT = "(?:\\h{1,4}+[\\p{L}\\p{M}]{1,20}+){0,5}?\\h{1,4}+";
    private static final String DELIVERY = "(?:(?:reply|send|sent|write|forward|forwarded)" + OBJECT + "to"
            + "|(?:envi(?:e|ar)|mande|escreva|responda|segue|seguir)" + OBJECT + "(?:a|para))";
    private static final String SPANISH_LABEL = "(?:correo(?:\\h{1,4}electr[oó]nico)?|buz[oó]n)"
            + "(?:\\h{1,4}(?:a|es))?";
    private static final String SPANISH_DELIVERY = "(?:(?:env[ií](?:a|e|ar)|escr[ií]beme|remitir|responder"
            + "|mandan?|llegar|llegue|van?)" + OBJECT + "a|compart(?:e|ir)" + OBJECT + "con)";
    private static final String GAP = "(?:\\h{0,4}[:=]\\h{0,4}|\\h{1,4})['‘\"“(«]?";
    // A field qualifier may precede or follow the colon. Keep it out of a split local part.
    private static final String QUALIFIER = "(?:private|personal|work|business|primary|secondary|preferred"
            + "|shared|compartid[oa]|compartilhad[oa]|privad[oa]|particular|pessoal|principal|alternativ[oa]|profissional|laboral|institucional)";
    // A final word such as "com" or "test" can be prose. Limit continuations to a short list.
    private static final String END = "(?=\\h{0,4}(?:\\z|\\R|[,;|)\\]}>\"'’”»]|[.?!](?=\\s|\\z))"
            + "|\\h{1,4}+(?:before|after|antes|depois|despu[eé]s|en|de)\\h)";
    private static final String SUFFIX = "(?:(?:com|org|edu|gov|net)(?:\\.br)?|mil|info|biz|io|dev|app|test)";
    private static final String SPACE = "\\h{1,3}+";
    private static final String DOT = "(?:\\.\\h{0,3}+|" + SPACE + ")";
    private static final String HOST = "[\\p{L}0-9][\\p{L}\\p{M}0-9-]{0,62}+(?<!-)";
    private static final String PART = "[\\p{L}0-9][\\p{L}\\p{M}0-9._+'’-]{1,62}";
    // A split local part must never extend a complete @host.tld.
    private static final String FIRST = "(?!(?:to|for|is|a|para|es|é|send|email|address)\\h)"
            + "\\p{L}(?:[\\p{L}\\p{M}]{1,23}+\\.?|\\.)" + SPACE;
    private static final String SPLIT = EmailPatterns.LOCAL + "{1,64}+@" + HOST + "\\.?" + SPACE;

    // Without '@', distinguish a damaged separator from a public host. An embedded
    // capital alone (e.g. helpCenter.org) needs a second signal in the local part.
    private static final String MARKED = "[\\p{L}\\p{M}]{1,32}+[0-9._+-][\\p{L}\\p{M}0-9._+'’-]{0,31}";
    private static final String LOWER_HOST = "\\h{0,2}+(?-i:\\p{Ll})[\\p{L}0-9-]{1,61}+(?<!-)";
    private static final String CAPITAL = "(?-i:(?<=[\\p{Ll}0-9])[A-Z]{1,2})" + LOWER_HOST;
    private static final String SYMBOL = "(?:\\p{Sc}|\\((?-i:[A-Z]{0,2}))" + LOWER_HOST;
    private static final String DAMAGED = "(?:" + PART + SYMBOL
            + "|(?:" + MARKED + "|" + FIRST + PART + ")" + CAPITAL + ")" + DOT;

    // Outside a field, require an intact '@' and displaced dot, an unmatched '(' in
    // place of '@', or a tag or numbered local part with a strong case transition.
    private static final String TAG = "\\p{L}[\\p{L}\\p{M}0-9.'’-]{0,31}+[+_][\\p{L}0-9-]{1,31}";
    private static final String NUMBERED = "\\p{L}[\\p{L}\\p{M}.-]{0,31}+[0-9]{1,5}+";
    private static final Pattern DISTINCT = Pattern.compile(START + "['‘\"“«]?("
            + "(?:\\p{L}" + EmailPatterns.LOCAL + "{0,63}+@" + HOST + "\\." + SPACE
            + "|(?:" + PART + "\\((?-i:[A-Z]{0,2})" + LOWER_HOST + "|" + TAG + CAPITAL
            + "|" + NUMBERED + "(?-i:[A-Z]{2})" + LOWER_HOST + ")" + DOT + ")"
            + SUFFIX + ")" + END);
    private static final Pattern CLOSE = Pattern.compile("\\h{0,4}+\\)");

    // With a mailbox label, also allow a lost '@' after a tag, or between digit and letter groups.
    private static final String LOST = "[\\p{L}0-9][\\p{L}\\p{M}0-9.-]{0,61}+"
            + "[+_][\\p{L}0-9][\\p{L}\\p{M}0-9.-]{2,62}\\.";
    private static final String LABELED = "(?:" + LOST
            + "|\\p{L}{2,32}+\\.[0-9]{1,5}+\\p{L}{3,32}+\\."
            + "|\\p{L}{2,32}+[0-9]{1,5}+" + SPACE + "\\p{L}{3,32}+" + SPACE + ")";

    private static final Pattern STANDARD = fields(LABEL, DELIVERY, SUFFIX);
    private static final Pattern SPANISH = fields(SPANISH_LABEL, SPANISH_DELIVERY,
            "(?:" + SUFFIX + "|(?:(?:com|edu|gob|org|net)\\.)?(?:es|ar|cl|co|mx|pe|uy))");

    private OcrMailbox() {}

    private static Pattern fields(String label, String delivery, String suffix) {
        // A consumed qualifier must not backtrack into the restoration permission.
        String separator = GAP + "(?:" + QUALIFIER + GAP + ")?+";
        String field = label + separator;
        return Pattern.compile(START + "(?:(?:" + label + "|" + delivery + ")" + separator
                + "((?:(?:" + FIRST + ")?" + SPLIT + "|" + DAMAGED + ")" + suffix + ")"
                + "|" + field + "(" + LABELED + suffix + "))" + END);
    }

    static void collect(String text, List<Hit> hits) {
        collect(STANDARD, text, hits);
        collect(DISTINCT, text, hits);
    }

    static List<Hit> spanish(String text) {
        var hits = new ArrayList<Hit>();
        collect(SPANISH, text, hits);
        return hits;
    }

    private static void collect(Pattern pattern, String text, List<Hit> hits) {
        var matches = pattern.matcher(text);
        while (matches.find()) {
            int value = matches.start(1) >= 0 ? 1 : 2;
            int end = matches.end(value);
            // A balanced pair is more likely to be a parenthetical link or function call.
            if (CLOSE.matcher(text).region(end, text.length()).lookingAt() && matches.group(value).contains("(")) {
                continue;
            }
            hits.add(new Hit("EMAIL", matches.start(value), end));
        }
    }
}

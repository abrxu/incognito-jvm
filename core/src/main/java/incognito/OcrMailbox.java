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
            + "|(?:(?:re)?envi(?:e|ar)|mand(?:a|e|ar)|encaminh(?:e|ar)|escrev(?:a|er)|responda|segue|seguir)"
            + OBJECT + "(?:a|pa?ra)|(?:re)?envia" + OBJECT + "pa?ra"
            + "|compartilh(?:a|e|ar)" + OBJECT + "com|(?:mensagem|c[oó]pia) para|aos cuidados de)";
    private static final String SPANISH_LABEL = "(?:correo(?:\\h{1,4}electr[oó]nico)?|buz[oó]n)"
            + "(?:\\h{1,4}(?:a|es|del?(?:\\h{1,4}+\\p{L}{1,20}+){1,3},))?";
    private static final String SPANISH_DELIVERY = "(?:(?:(?:re)?env[ií](?:as?|ás|ad|es?|ar)"
            + "|escr[ií]b(?:e(?:me|le)?|ir)|remitir(?:se)?|responder"
            + "|mandan?|llegar|llegue|van?|dirigid[oa]|a[ñn]adir|copia)" + OBJECT + "a"
            + "|(?:compart(?:e|ir)|prueb(?:a|en))" + OBJECT + "con|reciben? en|recibe)";
    private static final String GAP = "(?:\\h{0,4}[:=]\\h{0,4}|\\h{1,4})['‘\"“(«]?";
    // A field qualifier may precede or follow the colon. Keep it out of a split local part.
    private static final String QUALIFIER = "(?:private|personal|work|business|primary|secondary|preferred"
            + "|shared|compartid[oa]|compartilhad[oa]|privad[oa]|particular|pessoal|principal|alternativ[oa]|profissional|laboral|institucional)";
    // Neither the preposition nor a qualifier may backtrack into the restoration permission.
    private static final String SEPARATOR = GAP + "(?:de" + GAP + ")?+(?:" + QUALIFIER + GAP + ")?+";
    private static final String ADDRESS_CAPTION = "é o endere[çc]o";
    private static final String SPANISH_CAPTION = "es la (?:cuenta|direcci[oó]n)";
    private static final String SUFFIX = "(?:(?:com|org|edu|gov|net)(?:\\.br)?|mil|info|biz|io|dev|app|test)";
    // Every standard OCR rule retains a dot or horizontal space before the suffix.
    private static final Pattern POSSIBLE_SUFFIX = Pattern.compile("(?iu)[.\\h]" + SUFFIX);
    // A final word such as "com" or "test" can be prose. Limit continuations to a short list.
    private static final String END = "(?=\\h{0,4}(?:\\z|\\R|[,;|)\\]}>\"'’”»]|[.?!](?=\\s|\\z))"
            + "|\\h{1,4}+" + SUFFIX + "(?=[.?!](?:\\s|\\z)|\\z)"
            + "|\\h{1,4}+(?:before|after|antes|depois|despu[eé]s|en|de|em|com|para|que|quando|cuando|hasta|ainda"
            + "|[ey]|al|nos|[—–]|por|sin|s[ií]|est[aá]|at[eé]|" + ADDRESS_CAPTION + "|" + SPANISH_CAPTION + ")\\h)";
    private static final String SPACE = "\\h{1,3}+";
    private static final String DOT = "(?:\\.\\h{0,3}+|" + SPACE + ")";
    private static final String HOST = "[\\p{L}0-9][\\p{L}\\p{M}0-9-]{0,62}+(?<!-)";
    // Keep intermediate dots mandatory. Only the final dot may disappear entirely.
    // Try the shortest tail first so a suffix ends the address before a following word.
    private static final String HOST_TAIL = "(?:\\.\\h{0,2}+" + HOST + "){0,2}?" + DOT;
    private static final String PART = "[\\p{L}0-9][\\p{L}\\p{M}0-9._+'’-]{1,62}";
    // A split local part must never extend a complete @host.tld.
    private static final String FIRST = "(?!(?:to|for|is|a|para|de|es|é|send|email|address)\\h)"
            + "\\p{L}(?:[\\p{L}\\p{M}]{1,23}+\\.?|\\.)" + SPACE;
    private static final String SPLIT = EmailPatterns.LOCAL + "{1,64}+@" + HOST + "\\.?" + SPACE;

    // Without '@', distinguish a damaged separator from a public host. An embedded
    // capital alone (e.g. helpCenter.org) generally needs a second signal in the local part.
    private static final String MARKED = "[\\p{L}\\p{M}]{1,32}+[0-9._+-][\\p{L}\\p{M}0-9._+'’-]{0,31}";
    private static final String LOWER_HOST = "\\h{0,2}+(?-i:\\p{Ll})[\\p{L}0-9-]{1,61}+(?<!-)";
    private static final String CAPITAL = "(?-i:(?<=[\\p{Ll}0-9])[A-Z]{1,2})" + LOWER_HOST;
    private static final String BROKEN_AT = "\\((?-i:[A-Z0-9'’]{0,2})";
    private static final String SYMBOL = "(?:\\p{Sc}|" + BROKEN_AT + "|(?-i:[A-Z]['’:%]|['’]|[:%][A-Z]))" + LOWER_HOST;
    private static final String DAMAGED = "(?:(?:" + FIRST + ")?" + PART + SYMBOL
            + "|(?:" + MARKED + "|" + FIRST + "(?:" + PART + "|\\p{L}))" + CAPITAL + ")" + HOST_TAIL;

    // Outside a field, require an intact '@' and displaced dot, an unmatched '(' in
    // place of '@', or a tagged or numbered local part with a likely OCR substitution.
    private static final String TAG = "\\p{L}[\\p{L}\\p{M}0-9.'’-]{0,31}+[+_][\\p{L}0-9-]{1,31}";
    private static final String PLUS = "\\p{L}[\\p{L}0-9.-]{0,31}+\\+";
    private static final String NUMBERED = "\\p{L}[\\p{L}\\p{M}.-]{0,31}+[0-9]{1,5}+";
    private static final Pattern DISTINCT = Pattern.compile(START + "['‘\"“«]?("
            + "(?:\\p{L}" + EmailPatterns.LOCAL + "{0,63}+@" + HOST + "\\." + SPACE
            + "|(?:" + PART + BROKEN_AT + LOWER_HOST + "|" + TAG + CAPITAL
            + "|" + PLUS + "(?-i:\\p{Ll}{3,31}g\\p{Ll}{4,32}+)"
            + "|" + NUMBERED + "(?-i:[A-Z]{2})" + LOWER_HOST + ")" + HOST_TAIL + ")"
            + SUFFIX + ")" + END);
    private static final Pattern CLOSE = Pattern.compile("\\h{0,4}+\\)");

    // With a mailbox label, also allow a lost '@' after a tag, or between digit and letter groups.
    private static final String LOST = "[\\p{L}0-9][\\p{L}\\p{M}0-9.-]{0,61}+"
            + "[+_][\\p{L}0-9][\\p{L}\\p{M}0-9.-]{2,62}\\.";
    private static final String GLYPH = "(?-i:[GQOWD])";
    private static final String CASE_CHANGE = "(?-i:\\p{Ll}{4,32}+[GQ]\\h{0,2}+\\p{Ll}{4,32}+)" + HOST_TAIL;
    // A mailbox label or delivery instruction can support a tag, a likely OCR glyph,
    // or even a lowercase 'g' between two long runs of letters.
    private static final String CUED = "(?:" + PLUS + "[\\p{L}0-9-]{5,62}+" + HOST_TAIL
            + "|(?-i:\\p{Ll}{2,32}+)" + GLYPH + LOWER_HOST + "\\.?" + SPACE
            + "|" + CASE_CHANGE
            + "|(?-i:\\p{Ll}{7,32}g\\p{Ll}{6,32}+)\\."
            + "|\\p{L}{2,32}+" + SPACE + GLYPH + LOWER_HOST + HOST_TAIL + ")";
    private static final String LABELED = "(?:" + LOST
            + "|\\p{L}{2,32}+" + SPACE + "[0-9]{1,5}+\\h{0,3}+\\p{L}{3,32}+\\."
            + "|\\p{L}{2,32}+\\.[0-9]{1,5}+\\p{L}{3,32}+\\."
            + "|\\p{L}{2,32}+[0-9]{1,5}+" + SPACE + "\\p{L}{3,32}+" + SPACE + ")";

    private static final Pattern STANDARD = fields(LABEL, DELIVERY, SUFFIX);
    private static final String SPANISH_SUFFIX = "(?:" + SUFFIX
            + "|(?:(?:com|edu|gob|org|net)\\.)?(?:es|ar|cl|co|mx|pe|uy))";
    private static final Pattern SPANISH = fields(SPANISH_LABEL, SPANISH_DELIVERY, SPANISH_SUFFIX);

    // A preposition alone can also introduce navigation to a numbered public host.
    private static final Pattern NUMBERED_DESTINATION = Pattern.compile(START
            + "(?:resposta|entrega|convite|mensagem)" + OBJECT + "em" + SPACE
            + "(\\p{L}{2,32}+[0-9]{1,5}+" + GLYPH + LOWER_HOST + HOST_TAIL + SUFFIX + ")" + END);
    // A reference to an account can precede or follow the value.
    private static final Pattern ACCOUNT = account("caixa|conta|endere[çc]o(?: novo)?|uso", ADDRESS_CAPTION, SUFFIX);
    private static final Pattern SPANISH_ACCOUNT = account("desde|cuenta", SPANISH_CAPTION, SPANISH_SUFFIX);

    private OcrMailbox() {}

    private static Pattern fields(String label, String delivery, String suffix) {
        String field = label + "(?:(?:\\h{1,4}+\\p{L}{1,20}+){1,5}(?=\\h{0,4}[:=]))?+" + SEPARATOR;
        String address = "(?:" + FIRST + ")?" + SPLIT + "|" + DAMAGED + "|" + CUED;
        return Pattern.compile(START + "(?:(?:" + field + "|" + delivery + SEPARATOR + ")"
                + "((?:" + address + ")" + suffix + ")"
                + "|" + field + "(" + LABELED + suffix + "))" + END);
    }

    private static Pattern account(String before, String after, String suffix) {
        return Pattern.compile(START + "(?:(?:" + before + ")" + SEPARATOR
                + "((?:" + DAMAGED + "|" + CASE_CHANGE + ")" + suffix + ")" + END
                + "|(\\p{L}{4,32}" + GLYPH + LOWER_HOST + "\\." + suffix + ")(?=\\h{1,4}" + after + "\\b))");
    }

    static void collect(String text, List<Hit> hits) {
        if (!POSSIBLE_SUFFIX.matcher(text).find()) {
            return;
        }
        collect(STANDARD, text, hits);
        collect(ACCOUNT, text, hits);
        collect(NUMBERED_DESTINATION, text, hits);
        collect(DISTINCT, text, hits);
    }

    static List<Hit> spanish(String text) {
        var hits = new ArrayList<Hit>();
        collect(SPANISH, text, hits);
        collect(SPANISH_ACCOUNT, text, hits);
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

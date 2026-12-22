package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Pattern;

import incognito.Detector.Hit;

/** Non-capturing fragments shared by labeled field detection and the adjacent name boundary. */
final class OcrPhone {
    private static final String SPACE = "\\h{0,4}+";
    private static final String WORD_GAP = "\\h{1,4}+";
    private static final String LABEL = labels("telefone", "telephone", "tel", "fone", "celular", "cel",
            "fixo", "contato", "whatsapp", "whats", "zap", "phone", "ph", "mobile", "cell", "contact", "landline");
    private static final String PREFIX = "(?:(?:n[úu]mer[o0] de|home|work|office|business|primary|alternate|cell|emergency)"
            + WORD_GAP + ")?";
    private static final String QUALIFIER = "(?:\\.?[\\h/]{1,5}+(?:res(?:id(?:encial)?)?|com(?:ercial)?"
            + "|fixo|m[óo]vel|alt|principal|telef[ôo]nico"
            + "|(?:de|para|p/) contato|d[ao] (?:titular|cliente)|" + LABEL + "))?";
    private static final String AREA_LABEL = "(?:\\.?" + SPACE + "(?:\\((?:com )?(?:ddi" + SPACE
            + "[+/]" + SPACE + ")?ddd\\)|com ddd))?";
    private static final String NUMBER = "(?:\\.?[\\h_]{1,4}+(?:n\\.?[o0º°]|n[úu]mero|number|num))?";
    private static final String REQUEST = "(?:ligue|ligar?|disque|call(?: me)?(?: back)?|callback|dial|text me|reach me)";
    private static final String LINK = "(?:" + WORD_GAP + "(?:é(?: o)?|e\\x{301}|eh|no|em|para|pra|p/|is|was|at|on|me at))?";
    private static final String MARK = "[\\h.:=#~\"'“”‘’,|>\\p{Pd}]";
    private static final String SEPARATOR = "(?:" + MARK + "{0,8}+\\R" + MARK + "{0,8}+|" + MARK + "{1,8}+|(?=[(+]))";

    // A hyphen glued to an identifier on either side of TEL can be part of a public code.
    private static final String FIELD = PREFIX + LABEL + QUALIFIER + AREA_LABEL + NUMBER;
    private static final String START = "(?<![\\p{L}\\p{N}]-)";
    private static final String END = LINK + "(?!-[\\p{L}\\p{N}])" + SEPARATOR;
    static final String CUE = START + "(?:" + FIELD + "|" + REQUEST + ")" + END;
    // Verbs like Call and Dial are also surnames. Only field labels can end an adjacent name.
    static final String FIELD_CUE = START + FIELD + END;

    // Keep lookalikes local to the number. Only group boundaries can wrap to another line.
    private static final String DIGIT = "[0-9OoIlSB]";
    private static final String DASH = "[\\p{Pd}.·]";
    private static final String BREAK = "(?:\\R" + SPACE + ")?+";
    private static final String GAP = SPACE + "(?:" + DASH + SPACE + ")?+" + BREAK;
    private static final String DIVIDER = SPACE + DASH + SPACE + BREAK;
    private static final String LAST = digits(3) + "(?!" + WORD_GAP + "[0-9][:hH][0-5][0-9])" + SPACE + DIGIT;
    private static final String BR_COUNTRY = "(?:(?:[0Oo]{2}" + SPACE + ")?5" + SPACE + "5|"
            + optionallyParenthesized("\\+" + SPACE + "[5S]" + SPACE + "[5S]") + ")";
    private static final String BR_AREA = optionallyParenthesized("(?:[0Oo]" + SPACE + ")?" + digits(2));
    private static final String BR_PREFIX = "(?:" + BR_COUNTRY + GAP + ")?" + BR_AREA + "(?:" + SPACE + "/"
            + SPACE + "|" + GAP + ")";
    private static final String BR = BR_PREFIX + "(?:9" + GAP + ")?" + digits(4) + GAP + LAST;
    private static final String US = optionallyParenthesized(digits(3)) + GAP + digits(3) + GAP + LAST;
    private static final String US_WITH_COUNTRY = "(?:\\+" + SPACE + "[1Il]|1)" + GAP + US;

    // Without an area code require explicit punctuation before the last four digits.
    private static final String LOCAL = "(?:(?:9" + SPACE + ")?" + digits(4) + "|" + digits(3) + ")" + DIVIDER + LAST;
    // A US area ending in 9 or a Brazilian landline starting in 9 can look like a mobile number.
    // Prefer complete groups before a following word, time or count. A separated final digit
    // can still belong to an eleven-digit mobile, so a space alone is insufficient.
    static final String NEXT_VALUE = WORD_GAP + "\\d(?:[:hH][0-5]\\d(?!\\d)|"
            + WORD_GAP + "(?iu:times?|vez|vezes)\\b)";
    private static final String TEN = "(?:" + BR_PREFIX + digits(4) + GAP + LAST + "|" + US + ")";
    private static final String COMPLETE = TEN + "(?=" + NEXT_VALUE + "|" + WORD_GAP + "[OoIlSB]"
            + WORD_GAP + "(?!(?iu:at|às)\\b)\\p{L})";
    static final String VALUE = "(?:" + COMPLETE + "|" + US_WITH_COUNTRY + "|" + BR + "|" + US + "|" + LOCAL + ")";
    private static final Pattern BEFORE_EMAIL = Pattern.compile("(" + TEN + ")" + WORD_GAP);

    private OcrPhone() {}

    // A phone can consume the first digit of a separate mailbox. Use only an actual EMAIL hit
    // to resolve this ambiguity. A final digit followed by "at 9.am" still belongs to the phone.
    static List<Hit> separateMailboxes(String text, List<Hit> fields, List<Hit> fallback) {
        List<Hit> result = fields;
        int cursor = 0;
        for (int i = 0; i < fields.size() && cursor < fallback.size(); i++) {
            var phone = fields.get(i);
            if (!phone.type().equals("PHONE")) {
                continue;
            }
            while (cursor < fallback.size() && fallback.get(cursor).start() <= phone.start()) {
                cursor++;
            }
            if (cursor == fallback.size()) {
                break;
            }
            var email = fallback.get(cursor);
            if (email.start() >= phone.end() || email.end() < phone.end() || !email.type().equals("EMAIL")) {
                continue;
            }
            var prefix = DetectionText.of(text.substring(phone.start(), email.start()));
            var number = BEFORE_EMAIL.matcher(prefix.text());
            if (number.matches()) {
                if (result == fields) {
                    result = new ArrayList<>(fields);
                }
                int end = prefix.original(new Hit("PHONE", 0, number.end(1))).end();
                result.set(i, new Hit("PHONE", phone.start(), phone.start() + end));
            }
        }
        return result;
    }

    private static String digits(int count) {
        return DIGIT + "(?:" + SPACE + DIGIT + "){" + (count - 1) + "}+";
    }

    private static String optionallyParenthesized(String code) {
        return "(?:\\(" + SPACE + code + SPACE + "\\)|" + code + ")";
    }

    // OCR can insert spaces between letters or confuse l, I and 1 in a label.
    private static String labels(String... words) {
        var choices = new StringJoiner("|", "(?:", ")");
        for (var word : words) {
            var letters = new StringJoiner("\\h{0,2}+");
            for (var letter : word.toCharArray()) {
                letters.add(switch (letter) {
                    case 's' -> "[s5]";
                    case 'o' -> "[o0]";
                    case 'i', 'l' -> "[il1]";
                    default -> String.valueOf(letter);
                });
            }
            choices.add(letters.toString());
        }
        return choices.toString();
    }
}

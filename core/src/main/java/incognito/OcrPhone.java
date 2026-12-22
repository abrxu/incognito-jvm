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
    private static final String ENGLISH_LABEL = "(?:" + labels("telephone", "tel", "phone", "ph", "mobile", "cell", "landline")
            + "|" + labels("voicemail") + "(?:" + WORD_GAP + "from)?|(?:contact|call ?back)" + WORD_GAP + "number)";
    private static final String LABEL = "(?:" + ENGLISH_LABEL + "|" + labels("telefone", "fone", "celular", "cel",
            "fixo", "contato", "whatsapp", "whats", "zap", "contact") + ")";
    private static final String PREFIX = "(?:(?:n[úu]mer[o0] de|home|work|office|business|primary|alternate|cell|emergency)"
            + WORD_GAP + ")?";
    private static final String QUALIFIER = "(?:\\.?[\\h/]{1,5}+(?:res(?:id(?:encial)?)?|com(?:ercial)?"
            + "|fixo|m[óo]vel|alt|principal|telef[ôo]nico"
            + "|(?:de|para|p/) contato|d[ao] (?:titular|cliente)|" + LABEL + "))?";
    private static final String AREA_LABEL = "(?:\\.?" + SPACE + "(?:\\((?:com )?(?:ddi" + SPACE
            + "[+/]" + SPACE + ")?ddd\\)|com ddd))?";
    private static final String NUMBER = "(?:\\.?[\\h_]{1,4}+(?:n\\.?[o0º°]|n[úu]mero|number|num))?";
    private static final String CALL = "(?:call(?: (?:me|us))?(?: back)?|call(?:ed)? from|callback|dial|text me|reach me)";
    private static final String REQUEST = "(?:ligue|ligar?|disque|chamada de|liga[çc][ãa]o de|" + CALL + ")";
    private static final String LINK = "(?:" + WORD_GAP + "(?:é(?: o)?|e\\x{301}|eh|no|em|para|pra|p/|is|was|at|on|me at))?";
    private static final String MARK = "[\\h.:=#~\"'“”‘’,|>\\p{Pd}]";
    private static final String SEPARATOR = "(?:" + MARK + "{0,8}+\\R" + MARK + "{0,8}+|" + MARK + "{1,8}+|(?=[(+]))";

    // A hyphen glued to an identifier on either side of TEL can be part of a public code.
    private static final String FIELD = PREFIX + LABEL + QUALIFIER + AREA_LABEL + NUMBER;
    private static final String START = "(?<![\\p{L}\\p{N}]-)";
    private static final String END = LINK + "(?!-[\\p{L}\\p{N}])" + SEPARATOR;
    static final String CUE = START + "(?:" + FIELD + "|" + REQUEST + ")" + END;
    // Verbs like Call and Dial are also surnames. Only field labels can end an adjacent name.
    private static final String FIELD_CUE = START + FIELD + END;

    private static final String ENGLISH_FIELD = PREFIX + ENGLISH_LABEL + NUMBER;
    static final String LOCAL_CUE = START + "(?:" + ENGLISH_FIELD + "|" + CALL + ")" + END;

    // Keep lookalikes local to the number. Only group boundaries can wrap to another line.
    private static final String DIGIT = "[0-9OoIlSBZ]";
    private static final String DASH = "[\\p{Pd}.·]";
    private static final String BREAK = "(?:\\R" + SPACE + ")?+";
    private static final String GAP = SPACE + "(?:" + DASH + SPACE + ")?+" + BREAK;
    private static final String DIVIDER = SPACE + DASH + SPACE + BREAK;

    // "Time" often heads the next form field, including the Portuguese word for team.
    private static final String CLOCK = WORD_GAP + "\\d[:hH][0-5]\\d(?!\\d)";
    private static final String TIME_FIELD = "(?:" + WORD_GAP + "(?:zone|of|respons[áa]vel)\\b"
            + "|(?:" + WORD_GAP + "[\\p{L}\\p{M}]{1,20}+){0,3}" + SPACE + "[:=])";
    static final String NEXT_VALUE = "(?:" + CLOCK + "|" + WORD_GAP + "(?iu:\\d" + WORD_GAP
            + "(?:times|vez|vezes)|1" + WORD_GAP + "time(?!" + TIME_FIELD + "))\\b)";
    private static final String LAST = digits(3) + "(?!" + CLOCK + ")" + SPACE + DIGIT;
    private static final String BR_COUNTRY = "(?:(?:[0Oo]{2}" + SPACE + ")?5" + SPACE + "5|"
            + optionallyParenthesized("\\+" + SPACE + "[5S]" + SPACE + "[5S]") + ")";
    private static final String BR_AREA = optionallyParenthesized("(?:[0Oo]" + SPACE + ")?" + digits(2));
    private static final String BR_PREFIX = "(?:" + BR_COUNTRY + GAP + ")?" + BR_AREA + "(?:" + SPACE + "/"
            + SPACE + "|" + GAP + ")";
    private static final String BR = BR_PREFIX + "(?:9" + GAP + ")?" + digits(4) + GAP + LAST;
    private static final String US = optionallyParenthesized(digits(3)) + GAP + digits(3) + GAP + LAST;
    // A slash can also divide references. Restrict only this format, allowing
    // unrelated headings such as "No caller ID—Call back at" before a number.
    private static final String NOT_REFERENCE = "(?<!\\b(?:sku|ref)\\p{Pd})";
    static final String SLASH_CUE = NOT_REFERENCE + CUE;
    static final String US_SLASH = intact(3) + SPACE + "/" + SPACE + intact(3) + SPACE
            + "\\p{Pd}" + SPACE + intact(4);
    private static final String US_WITH_COUNTRY = "(?:\\+" + SPACE + "[1Il]|1)" + GAP + US;

    // Local numbers under general cues require punctuation before the final four digits.
    private static final String LOCAL = "(?:(?:9" + SPACE + ")?" + digits(4) + "|" + digits(3) + ")" + DIVIDER + LAST;

    // A US area ending in 9 or a Brazilian landline starting in 9 can look like a mobile number.
    // Prefer complete groups before a following word, time or count. A separated final digit
    // can still belong to an eleven-digit mobile, so a space alone is insufficient.
    private static final String TEN = "(?:" + BR_PREFIX + digits(4) + GAP + LAST + "|" + US + ")";
    private static final String COMPLETE = TEN + "(?=" + NEXT_VALUE + "|" + WORD_GAP + "[OoIlSBZ]"
            + WORD_GAP + "(?!(?iu:at|às)\\b)\\p{L})";
    static final String VALUE = "(?:" + COMPLETE + "|" + US_WITH_COUNTRY + "|" + BR + "|" + US + "|" + LOCAL + ")";

    // With no area code or punctuation, require a specific English phone cue and two intact groups.
    private static final String GROUP_END = "(?![.\\p{Pd}/][\\p{L}\\p{N}])"
            + "(?!" + WORD_GAP + "[0-9]{2,4}" + SPACE + "(?:$|[,;]|\\.(?!\\w)))";
    static final String SPACED_LOCAL = intact(3) + WORD_GAP + intact(4) + GROUP_END;
    static final String NEXT_FIELD = FIELD_CUE + "(?=\\+\\h{0,3}\\d|(?-i:" + VALUE + "))|"
            + NOT_REFERENCE + FIELD_CUE + "(?=(?-i:" + US_SLASH + "))|"
            + START + ENGLISH_FIELD + END + "(?=(?-i:" + SPACED_LOCAL + "))";

    // Without a label require literal country digits, an area code, and a separate last group.
    static final String INTERNATIONAL_CUE = "(?=\\+)(?<![\\p{L}\\p{M}\\p{N}_@#+.\\p{Pd}])"
            + "(?<![0-9=+*/]\\h{0,8})(?<!\\b(?:sku|id|ref|code|c[oó]d(?:igo)?)[.\\h:#=]{1,8})";
    private static final String GROUP_GAP = "(?=[\\h\\p{Pd}.·\\v])" + GAP;
    private static final String FINAL_GROUP = GROUP_GAP + "(?=(?:" + DIGIT + SPACE + "){0,3}[0-9])"
            + digits(3) + "(?!" + NEXT_VALUE + ")" + SPACE + DIGIT;
    static final String INTERNATIONAL = "\\+(?:1" + GAP + optionallyParenthesized(digits(3))
            + GAP + digits(3) + FINAL_GROUP
            + "|55" + GAP + optionallyParenthesized(digits(2))
            + GAP + "(?:9" + GAP + ")?" + digits(4) + FINAL_GROUP + ")"
            + GROUP_END + "(?!\\h{0,8}[=+*/])";

    private static final Pattern SLASH_NUMBER = Pattern.compile(US_SLASH);
    private static final Pattern BEFORE_EMAIL = Pattern.compile("(" + TEN + "|" + SPACED_LOCAL + ")" + WORD_GAP);

    private OcrPhone() {}

    // A phone can consume digits from a separate mailbox. Use only an actual EMAIL hit
    // to resolve this ambiguity. A final digit followed by "at 9.am" still belongs to the phone.
    static List<Hit> separateMailboxes(String text, List<Hit> fields, List<Hit> fallback) {
        List<Hit> result = fields;
        int cursor = 0;
        for (int i = 0; i < fields.size() && cursor < fallback.size(); i++) {
            var field = fields.get(i);
            if (!field.type().equals("PHONE") && !field.type().equals("CPF")) {
                continue;
            }
            while (cursor < fallback.size() && fallback.get(cursor).start() <= field.start()) {
                cursor++;
            }
            if (cursor == fallback.size()) {
                break;
            }
            var email = fallback.get(cursor);
            if (email.start() >= field.end() || email.end() < field.end() || !email.type().equals("EMAIL")) {
                continue;
            }
            var replacement = beforeMailbox(text, field, email);
            if (replacement != field) {
                if (result == fields) {
                    result = new ArrayList<>(fields);
                }
                result.set(i, replacement);
            }
        }
        return result;
    }

    private static Hit beforeMailbox(String text, Hit field, Hit email) {
        var prefix = DetectionText.of(text.substring(field.start(), email.start()));
        // The part before a comma or slash cannot stand alone as a CPF or US number.
        if (field.type().equals("CPF")) {
            return prefix.text().contains(",") ? email : field;
        }
        if (prefix.text().contains("/") && SLASH_NUMBER.matcher(
                DetectionText.of(text.substring(field.start(), field.end())).text()).matches()) {
            return email;
        }
        var number = BEFORE_EMAIL.matcher(prefix.text());
        if (!number.matches()) {
            return field;
        }
        int end = prefix.original(new Hit("PHONE", 0, number.end(1))).end();
        return new Hit("PHONE", field.start(), field.start() + end);
    }

    private static String intact(int count) {
        return "(?=" + DIGIT + "{0," + (count - 1) + "}[0-9])" + DIGIT + "{" + count + "}";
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

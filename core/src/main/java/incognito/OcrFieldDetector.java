package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Allow digit lookalikes only within a labeled field. Keep the original spelling for restoration. */
final class OcrFieldDetector implements Detector {
    private static final String DIGIT = "[0-9OoIl]";
    private static final String SPACE = "\\h{0,3}+";
    private static final String DOT = SPACE + "(?:\\." + SPACE + ")?";
    private static final String DASH = SPACE + "(?:-" + SPACE + ")?";
    private static final String PHONE_GAP = SPACE + "(?:[-.]" + SPACE + ")?";
    private static final String FIELD_GAP = "[\\h.:=#~\"']{1,8}+";
    // A glued CEP prefix can also be a product code in prose. Allow it only at the start of a line.
    static final String POSTAL_CUE = "(?:c\\h{0,2}e\\h{0,2}p" + FIELD_GAP + "|(?m:^cep))";
    private static final String PHONE_CUE = "(?:tel(?:efone|ephone|/cel)?|fone|cel(?:ular|l)?|ph(?:one)?|mobile|contact)"
            + "(?:\\h{1,4}(?:n[o0]|number|resid|alt))?";
    private static final String DATE_CUE = "(?:nasc(?:im(?:ento)?)?|d\\.?o\\.?b|b[i1]rthdate|date of b[i1]rth)"
            + "(?:\\h{0,4}\\((?:mm/dd|dd/mm)/yyyy\\))?";
    private static final String SSN_CUE = "(?:ssn(?:/t[i1l]n)?|social security number|soc\\.? sec\\.? n[o0])";
    private static final String DATE_DIGIT = "[0-9OoIlB]";
    private static final String DATE_PART = DATE_DIGIT + SPACE + DATE_DIGIT;
    private static final String DATE_GAP = SPACE + "[-./,]" + SPACE;
    private static final String YEAR = DATE_DIGIT + "{4}";
    private static final String PHONE_END = DIGIT + "{2}" + SPACE + DIGIT + "{2}";
    private static final String BR_PHONE = "(?:\\+55" + PHONE_GAP + ")?" + area(2) + PHONE_GAP
            + "(?:9" + SPACE + ")?" + DIGIT + "{4}" + PHONE_GAP + PHONE_END;
    private static final String US_PHONE = "(?:\\+?1" + PHONE_GAP + ")?" + area(3) + PHONE_GAP
            + DIGIT + "{3}" + PHONE_GAP + PHONE_END;

    private record Field(String type, String cue, String value) {}

    private static final List<Field> FIELDS = List.of(
            new Field("CPF", "c\\h{0,2}p\\h{0,2}f(?:\\h{0,4}d[ao] (?:titular|cliente))?" + FIELD_GAP,
                    DIGIT + "{3}" + DOT + DIGIT + "{3}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{2}"),
            new Field("CNPJ", "cnpj(?:\\h{1,4}(?:da )?(?:empresa|unidade))?" + FIELD_GAP,
                    "[a-zA-Z0-9]{2}\\.[a-zA-Z0-9]{3}\\.[a-zA-Z0-9]{3}/[a-zA-Z0-9]{4}-" + DIGIT + "{2}"),
            new Field("CEP", POSTAL_CUE, DIGIT + "{2}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{3}"),
            new Field("SSN", SSN_CUE + FIELD_GAP,
                    DIGIT + "{3}" + DASH + DIGIT + "{2}" + DASH + DIGIT + "{4}"),
            new Field("PHONE", PHONE_CUE + FIELD_GAP, BR_PHONE + "|" + US_PHONE + "|" + DIGIT + "{3}-" + PHONE_END),
            new Field("DATE_OF_BIRTH", DATE_CUE + FIELD_GAP, YEAR + DATE_GAP + DATE_PART + DATE_GAP + DATE_PART
                    + "|" + DATE_PART + DATE_GAP + DATE_PART + DATE_GAP + YEAR));

    // A complete OCR value may have no real digit until after the first separator or area code.
    // Keep the shorter digit cue for other formats. NameFields matches labels case-insensitively.
    static final String NEXT_FIELD = FIELDS.stream()
            .map(field -> field.cue + "(?=[(+]?[OoIl]{0,3}[0-9]|(?-i:" + field.value + "))")
            .collect(Collectors.joining("|", "(?:", ")"));

    private static final Pattern LABELED = compileFields();

    // One capture per field. \G lets the next label start immediately after a recognized value.
    private static Pattern compileFields() {
        String fields = FIELDS.stream().map(field -> "(?iu:" + field.cue + ")(" + field.value + ")")
                .collect(Collectors.joining("|"));
        String next = FIELDS.stream().map(Field::cue).collect(Collectors.joining("|"));
        String boundary = "(?:(?![\\p{L}\\p{M}\\p{N}_]|-[\\p{L}\\p{N}])|(?=(?iu:" + next + ")))";
        return Pattern.compile("(?:\\b|\\G)(?:" + fields + ")" + boundary);
    }

    private static String area(int length) {
        String code = DIGIT + "{" + length + "}";
        return "(?:\\(" + code + "\\)|" + code + ")";
    }

    // Require at least three actual digits in the value, even if nearby fields contain more.
    private static boolean hasDigits(String text, int start, int end) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (Character.isDigit(text.charAt(i)) && ++count == 3) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<Hit> detect(String text) {
        if (!hasDigits(text, 0, text.length())) {
            return List.of();
        }
        var matcher = LABELED.matcher(text);
        if (!matcher.find()) {
            return List.of();
        }
        var hits = new ArrayList<Hit>();
        do {
            int group = 1;
            while (matcher.start(group) < 0) {
                group++;
            }
            if (hasDigits(text, matcher.start(group), matcher.end())) {
                hits.add(new Hit(FIELDS.get(group - 1).type(), matcher.start(group), matcher.end()));
            }
        } while (matcher.find());

        return List.copyOf(hits);
    }
}

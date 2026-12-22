package incognito;

import java.util.List;
import java.util.regex.Pattern;

/** Allow digit lookalikes only within a labeled field. Keep the original spelling for restoration. */
final class OcrFieldDetector implements Detector {
    static final String POSTAL_CUE = "\\bc\\h{0,2}e\\h{0,2}p[\\h.:=#~\"']{0,8}+";

    private static final String DIGIT = "[0-9OoIl]";
    private static final String SPACE = "\\h{0,3}+";
    private static final String DOT = SPACE + "(?:\\." + SPACE + ")?";
    private static final String DASH = SPACE + "(?:-" + SPACE + ")?";
    private static final String PHONE_GAP = SPACE + "(?:[-.]" + SPACE + ")?";
    private static final String FIELD_GAP = "[\\h.:=#~\"']{1,8}+";
    private static final String PHONE_CUE = "\\b(?:tel(?:efone|ephone|/cel)?|fone|cel(?:ular|l)?|ph(?:one)?|mobile|contact)"
            + "(?:\\h{1,4}(?:n[o0]|number|resid|alt))?";
    private static final String DATE_CUE = "\\b(?:nasc(?:im(?:ento)?)?|d\\.?o\\.?b|b[i1]rthdate|date of b[i1]rth)"
            + "(?:\\h{0,4}\\((?:mm/dd|dd/mm)/yyyy\\))?";
    private static final String DATE_DIGIT = "[0-9OoIlB]";
    private static final String DATE_PART = DATE_DIGIT + SPACE + DATE_DIGIT;
    private static final String DATE_GAP = SPACE + "[-./,]" + SPACE;
    private static final String YEAR = DATE_DIGIT + "{4}";
    private static final String PHONE_END = DIGIT + "{2}" + SPACE + DIGIT + "{2}";
    private static final String BR_PHONE = "(?:\\+55" + PHONE_GAP + ")?" + area(2) + PHONE_GAP
            + "(?:9" + SPACE + ")?" + DIGIT + "{4}" + PHONE_GAP + PHONE_END;
    private static final String US_PHONE = "(?:\\+?1" + PHONE_GAP + ")?" + area(3) + PHONE_GAP
            + DIGIT + "{3}" + PHONE_GAP + PHONE_END;

    private static final Detector FIELDS = Detector.combine(
            field("CPF", "\\bc\\h{0,2}p\\h{0,2}f(?:\\h{0,4}d[ao] (?:titular|cliente))?" + FIELD_GAP,
                    DIGIT + "{3}" + DOT + DIGIT + "{3}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{2}"),
            field("CNPJ", "\\bcnpj(?:\\h{1,4}(?:da )?(?:empresa|unidade))?" + FIELD_GAP,
                    "[a-zA-Z0-9]{2}\\.[a-zA-Z0-9]{3}\\.[a-zA-Z0-9]{3}/[a-zA-Z0-9]{4}-" + DIGIT + "{2}"),
            field("CEP", POSTAL_CUE, DIGIT + "{2}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{3}"),
            field("SSN", "\\b(?:ssn(?:/t[i1l]n)?|social security number|soc\\.? sec\\.? n[o0])" + FIELD_GAP,
                    DIGIT + "{3}" + DASH + DIGIT + "{2}" + DASH + DIGIT + "{4}"),
            field("PHONE", PHONE_CUE + FIELD_GAP, BR_PHONE + "|" + US_PHONE + "|" + DIGIT + "{3}-" + PHONE_END),
            field("DATE_OF_BIRTH", DATE_CUE + FIELD_GAP, YEAR + DATE_GAP + DATE_PART + DATE_GAP + DATE_PART
                    + "|" + DATE_PART + DATE_GAP + DATE_PART + DATE_GAP + YEAR));

    private static String area(int length) {
        String code = DIGIT + "{" + length + "}";
        return "(?:\\(" + code + "\\)|" + code + ")";
    }

    private static Detector field(String type, String cue, String value) {
        var pattern = Pattern.compile("(?iu:" + cue + ")(" + value + ")(?![\\p{L}\\p{N}_])");
        return new RegexDetector(type, pattern, 1);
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
        var hits = FIELDS.detect(text);
        return hits.isEmpty() ? hits : hits.stream().filter(hit -> hasDigits(text, hit.start(), hit.end())).toList();
    }
}

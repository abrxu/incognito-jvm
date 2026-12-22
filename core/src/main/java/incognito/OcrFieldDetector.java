package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Allow digit lookalikes in labeled fields and explicitly international phones. */
final class OcrFieldDetector implements Detector {
    private static final String DIGIT = "[0-9OoIl]";
    private static final String SPACE = "\\h{0,3}+";
    private static final String DOT = SPACE + "(?:\\." + SPACE + ")?";
    private static final String DASH = SPACE + "(?:-" + SPACE + ")?";
    private static final String FIELD_GAP = "[\\h.:=#~\"']{1,8}+";
    private static final String CPF_LABEL = "c\\h{0,2}p\\h{0,2}f";
    private static final String CPF_ROLE = "(?:titular|cliente)";
    private static final String PRINTED_CPF = CPF_LABEL + "(?:\\h{0,4}d[ao] (?:"
            + CPF_ROLE + "|respons[áa]vel financeir[oa]))?" + FIELD_GAP;
    private static final String GROUP_SEPARATOR = "(?:\\.|" + SPACE + "," + SPACE + ")";
    private static final String SSN_HINT = "\\h{0,4}\\((?:nine|9)\\h{1,4}digits\\)";
    private static final String FIELD_START = "(?<![\\p{L}\\p{N}]\\p{Pd})";
    // compileFields handles ASCII '-' separately so a confirmed next label can follow it.
    private static final String FIELD_END = "(?![./\\p{Pd}&&[^-]][\\p{L}\\p{N}])";
    // A glued CEP prefix can also be a product code in prose. Allow it only at the start of a line.
    static final String POSTAL_CUE = "(?:c\\h{0,2}e\\h{0,2}p" + FIELD_GAP + "|(?m:^cep))";
    private static final String DATE_SEPARATOR = "(?:" + BirthDateDetector.FORM_SEPARATOR + "|" + FIELD_GAP + ")";
    private static final String DATE_CUE = BirthDateDetector.FIELD + DATE_SEPARATOR;
    private static final String SSN_CUE = "(?:ssn(?:/t[i1l]n)?|social security number|soc\\.? sec\\.? n[o0])";
    private static final String DATE_DIGIT = "[0-9OoIlB]";
    private static final String DATE_PART = DATE_DIGIT + SPACE + DATE_DIGIT;
    private static final String DATE_GAP = SPACE + "[-./,]" + SPACE;
    private static final String YEAR = DATE_DIGIT + "{4}";
    private record Field(String type, String cue, String value, int minimumDigits) {
        Field(String type, String cue, String value) {
            this(type, cue, value, 3);
        }

        String expression() {
            var field = "(?iu:" + cue + ")(" + value + ")";
            // Consume the form line outside the value capture and only for birth dates.
            return type.equals("DATE_OF_BIRTH") ? field + "(?:" + BirthDateDetector.UNDERLINE + ")?" : field;
        }

        String nameBoundary() {
            if (type.equals("DATE_OF_BIRTH")) {
                // In a name, bare Nascimento can be a surname. Require a real date before excluding it.
                String bare = "nascimento" + DATE_SEPARATOR + "(?-i:" + DATE_DIGIT + ")";
                return BirthDateDetector.NAME_BOUNDARY + "|(?!" + bare + ")" + cue + "(?=(?-i:" + value + "))";
            }
            return cue + "(?=[(+]?[OoIl]{0,3}[0-9]|(?-i:" + value + "))";
        }
    }

    private static final List<Field> FIELDS = List.of(
            new Field("CPF", CPF_LABEL + "(?:\\h{0,4}d[ao] " + CPF_ROLE + ")?" + FIELD_GAP,
                    DIGIT + "{3}" + DOT + DIGIT + "{3}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{2}"),
            // A comma can separate list items. Require both group marks and the final hyphen.
            new Field("CPF", FIELD_START + PRINTED_CPF,
                    "(?:" + DIGIT + "{3}" + GROUP_SEPARATOR + "){2}" + DIGIT + "{3}-" + DIGIT + "{2}" + FIELD_END),
            new Field("CNPJ", "cnpj(?:\\h{1,4}(?:da )?(?:empresa|unidade))?" + FIELD_GAP,
                    "[a-zA-Z0-9]{2}\\.[a-zA-Z0-9]{3}\\.[a-zA-Z0-9]{3}/[a-zA-Z0-9]{4}-" + DIGIT + "{2}"),
            new Field("CEP", POSTAL_CUE, DIGIT + "{2}" + DOT + DIGIT + "{3}" + DASH + DIGIT + "{3}"),
            new Field("SSN", SSN_CUE + FIELD_GAP,
                    DIGIT + "{3}" + DASH + DIGIT + "{2}" + DASH + DIGIT + "{4}"),
            new Field("SSN", FIELD_START + SSN_CUE + SSN_HINT + FIELD_GAP,
                    "(?:" + DIGIT + "{9}|" + DIGIT + "{3}-" + DIGIT + "{2}-" + DIGIT + "{4})" + FIELD_END),
            new Field("PHONE", OcrPhone.CUE, OcrPhone.VALUE),
            new Field("PHONE", OcrPhone.SLASH_CUE, OcrPhone.US_SLASH + FIELD_END),
            new Field("PHONE", OcrPhone.LOCAL_CUE, OcrPhone.SPACED_LOCAL),
            new Field("PHONE", OcrPhone.INTERNATIONAL_CUE, OcrPhone.INTERNATIONAL, 6),
            new Field("DATE_OF_BIRTH", DATE_CUE, YEAR + DATE_GAP + DATE_PART + DATE_GAP + DATE_PART
                    + "|" + DATE_PART + DATE_GAP + DATE_PART + DATE_GAP + YEAR));

    // A copied form can join a number straight to the next label. Require the mailbox itself too.
    private static final String MAILBOX = "e-?mail\\h{0,4}[:=]\\h{0,4}" + EmailPatterns.ADDRESS;
    private static final String FOLLOWING_CUE = FIELDS.stream().map(Field::cue)
            .collect(Collectors.joining("|", "(?=-?(?iu:" + MAILBOX + "|", "))"));

    // A complete OCR value may have no real digit until after the first separator or area code.
    // Keep the shorter digit cue for other formats. NameFields matches labels case-insensitively.
    static final String NEXT_FIELD = FIELDS.stream()
            .filter(field -> !field.type.equals("PHONE"))
            .map(Field::nameBoundary)
            .collect(Collectors.joining("|", "(?:" + OcrPhone.NEXT_FIELD + "|", ")"));

    private static final Pattern VALUES = compileFields();

    // One capture per field. \G lets the next label start immediately after a recognized value.
    private static Pattern compileFields() {
        String fields = FIELDS.stream().map(Field::expression).collect(Collectors.joining("|"));
        String boundary = "(?:(?![\\p{L}\\p{M}\\p{N}_]|-[\\p{L}\\p{N}])|" + FOLLOWING_CUE + ")";
        // All labels start with a letter (or OCR '1' for 'l'). Skip expensive alternatives
        // after a word and within numeric values, except for the explicit international cue.
        return Pattern.compile("(?=[\\p{L}1+])(?:\\b|\\G|(?=\\+))(?:" + fields + ")" + boundary);
    }

    // Count actual digits within each value. An unlabeled phone needs stronger evidence.
    private static boolean hasDigits(String text, int start, int end, int minimum) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (Character.isDigit(text.charAt(i)) && ++count == minimum) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<Hit> detect(String text) {
        if (!hasDigits(text, 0, text.length(), 3)) {
            return List.of();
        }
        var matcher = VALUES.matcher(text);
        if (!matcher.find()) {
            return List.of();
        }
        var hits = new ArrayList<Hit>();
        do {
            int group = 1;
            while (matcher.start(group) < 0) {
                group++;
            }
            Field field = FIELDS.get(group - 1);
            int start = matcher.start(group);
            int end = matcher.end(group);
            if (hasDigits(text, start, end, field.minimumDigits())) {
                hits.add(new Hit(field.type(), start, end));
            }
        } while (matcher.find());

        return List.copyOf(hits);
    }
}

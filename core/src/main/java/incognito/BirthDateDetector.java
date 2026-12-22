package incognito;

import java.util.List;
import java.util.regex.Pattern;

final class BirthDateDetector implements Detector {

    private static final String SPACE = "\\h{0,4}+";
    private static final String GAP = "\\h{1,4}+";
    private static final String DAY = "\\d(?:" + SPACE + "\\d)?";
    private static final String YEAR = "\\d(?:" + SPACE + "\\d){3}";
    private static final String SEPARATOR = SPACE + "[-./]" + SPACE;
    static final String NUMERIC = "(?:" + YEAR + SEPARATOR + DAY + SEPARATOR + DAY
            + "|" + DAY + SEPARATOR + DAY + SEPARATOR + YEAR + ")";
    private static final String EN_MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
            + "jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    private static final String EN_DAY = DAY + "(?:st|nd|rd|th)?";
    private static final String ENGLISH = "(?:" + EN_MONTH + GAP + EN_DAY + "|" + EN_DAY + GAP + EN_MONTH
            + "),?" + GAP + "(?:" + YEAR + "|['’]\\d{2})";
    private static final String PT_MONTH = "(?:janeiro|fevereiro|março|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro)";
    private static final String UNIT = "(?:um|dois|tr[eê]s|quatro|cinco|seis|sete|oito|nove)";
    private static final String TEEN = "(?:dez|onze|doze|treze|catorze|quatorze|quinze|dezesseis|dezessete|dezoito|dezenove)";
    private static final String TENS = "(?:vinte|trinta|quarenta|cinquenta|sessenta|setenta|oitenta|noventa)";
    private static final String TWO_DIGITS = "(?:" + TENS + "(?: e " + UNIT + ")?|" + TEEN + ")";
    private static final String SPOKEN_YEAR = "(?:mil novecentos|dois mil)(?: e (?:" + TWO_DIGITS + "|" + UNIT + "))?";
    private static final String PT_DAY = "(?:" + DAY + "|primeiro|" + UNIT + "|" + TEEN
            + "|(?:vinte|trinta)(?: e " + UNIT + ")?)";
    private static final String MONTH_NUMBER = "(?:" + UNIT + "|dez|onze|doze|0?[1-9]|1[0-2])";
    private static final String PORTUGUESE = PT_DAY + "(?: de " + PT_MONTH + "| do " + MONTH_NUMBER
            + ") de (?:" + YEAR + "|" + SPOKEN_YEAR + "|" + TWO_DIGITS + ")";
    private static final String VALUE = "(?:" + NUMERIC + "|" + PORTUGUESE + "|" + ENGLISH + ")";
    private static final String JOIN = "(?:[_-]|\\h{1,4}+)?";
    // Qualify field labels with a person role, without skipping arbitrary words or another field.
    private static final String PT_FIELD = "(?:(?:dia|data)" + JOIN + "(?:de" + JOIN + ")?)?nasc(?:im(?:ento)?|\\.)?"
            + "(?:" + GAP + "d[ao]" + GAP + "(?:dependente|paciente|titular|segurad[ao]|benefici[áa]ri[ao]"
            + "|pai|m[ãa]e|filh[ao]))?"
            + "(?:" + GAP + "por" + GAP + "extenso)?";
    private static final String EN_FIELD = "(?:b[i1]rth" + JOIN + "date|date" + JOIN + "of" + JOIN + "b[i1]rth|d\\.?o\\.?b\\.?)"
            + "(?:" + GAP + "of" + GAP + "(?:the" + GAP + ")?(?:dependent|patient|insured|beneficiary|applicant"
            + "|parent|mother|father|child|son|daughter))?";
    private static final String TEMPLATE = SPACE + "\\((?:dd/mm/(?:aaaa|yyyy)|mm/dd/yyyy|(?:yyyy|aaaa)-mm-dd)\\)";
    static final String FIELD = "(?:" + PT_FIELD + "|" + EN_FIELD + ")(?![\\p{L}\\p{M}\\p{N}_])(?:" + TEMPLATE + ")?";
    static final String FORM_SEPARATOR = SPACE + "(?:\\.{2,64}+|;)" + SPACE;
    private static final String CUE = "(?:" + FIELD + "|(?:nasci|nascid[oa]|nasceu|nacid[oa]|anivers[áa]rio|birthday|born)\\b)";
    // A correction can refer back across sentences, but another date field takes precedence.
    private static final String EN_DATE_KIND = "(?:issue|expiry|expiration|appointment|delivery)";
    private static final String PT_DATE_KIND = "(?:emiss[ãa]o|expedi[çc][ãa]o|validade|vencimento|consulta|entrega)";
    // "Appointment date" names a field, but "on the appointment form" just locates the DOB.
    private static final String OTHER_DATE = "(?:[.,:;!?|]" + SPACE + "(?:issued|expiry|expiration|appointment|delivery|"
            + PT_DATE_KIND + ")|(?<![\\p{L}\\p{M}])(?:" + EN_DATE_KIND + GAP + "date|date" + GAP + "of"
            + GAP + EN_DATE_KIND + "|data" + GAP + "d[aeo]" + GAP + PT_DATE_KIND + "))(?![\\p{L}\\p{M}])";
    private static final String CORRECTION = "(?:(?!" + OTHER_DATE + ")[^\\d\\v]){1,48}"
            + "(?<![\\p{L}\\p{M}\\p{N}_])(?:it" + GAP + "should (?:be|read)|[oa]" + GAP + "corret[ao] [eé])"
            + "|(?:(?!" + OTHER_DATE + ")[^\\d\\v.!?;]){1,48}(?:[.!?;]" + GAP + ")?"
            + "\\b(?:should (?:be|read)|corrected to|corret[ao] [eé])";
    private static final String LINK = "(?:(?:\\h{1,4}+(?:de|da|do|dela|dele|el|foi|consta|como|teste|test|marquei|registrad[oa]|"
            + "correç[ãa]o|corrigid[ao]|correction|corrected|is|was|as|é|em|para|on|to)){0,4}"
            + "|" + CORRECTION + ")[\\h:=,#\"'>–—-]{1,8}+";
    // A copied form can use a hyphen before a time or a neighboring field, e.g. "1978-SSN:".
    private static final String NEXT_CELL = "-(?:\\d{1,2}[:h]\\d{2}|[\\p{L}.]{1,24}(?:" + GAP + "[\\p{L}.]{1,24}){0,2}"
            + SPACE + "[:=])";
    // OCR can leave the end of the printed underline attached to the date. Keep "_id" distinct.
    static final String UNDERLINE = "_{1,64}+(?=[\\h\\v]|\\z)";
    private static final String END = "(?=T\\d{2}:|" + NEXT_CELL + "|(?![\\p{L}\\p{M}\\p{N}_]|-[\\p{L}\\p{N}]))";
    // Recognize the date without treating an underline as evidence against the surname Nascimento.
    static final String NAME_BOUNDARY = FIELD + "(?=(?:" + LINK + "|" + FORM_SEPARATOR + ")" + VALUE + END + ")";
    private static final Pattern LABELED = Pattern.compile("(?iu)\\b(?:" + CUE + LINK + "|" + FIELD + FORM_SEPARATOR + ")"
            + "(" + VALUE + ")(?:" + END + "|(?=" + UNDERLINE + "))");

    @Override
    public List<Hit> detect(String text) {
        return LABELED.matcher(text).results()
                .map(match -> new Hit("DATE_OF_BIRTH", match.start(1), match.end(1))).toList();
    }
}

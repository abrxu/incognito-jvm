package incognito;

import java.util.List;
import java.util.regex.Pattern;

final class BirthDateDetector implements Detector {

    private static final String SPACE = "\\h{0,4}+";
    private static final String GAP = "\\h{1,4}+";
    private static final String DAY = "\\d(?:" + SPACE + "\\d)?";
    private static final String YEAR = "\\d(?:" + SPACE + "\\d){3}";
    private static final String SEPARATOR = SPACE + "[-./]" + SPACE;
    private static final String NUMERIC = "(?:" + YEAR + SEPARATOR + DAY + SEPARATOR + DAY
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
    private static final String JOIN = "(?:[_-]|\\h{1,4}+)?";
    private static final String CUE = "(?:(?:(?:dia|data)" + JOIN + "(?:de" + JOIN + ")?)?nasc(?:imento)?|nasci|nascid[oa]|nasceu|"
            + "nacid[oa]|anivers[áa]rio|birth" + JOIN + "date|date" + JOIN + "of" + JOIN + "birth|birthday|born|dob)";
    private static final String LINK = "(?:(?:\\h{1,4}+(?:de|da|do|dela|dele|el|foi|consta|como|teste|test|marquei|registrad[oa]|"
            + "correç[ãa]o|corrigid[ao]|correction|corrected|is|was|as|é|em|para|on|to)){0,4}"
            + "|[^\\d\\r\\n]{1,48}\\b(?:should (?:be|read)|corrected to|corret[ao] [eé]))[\\h:=,#\"'>–—-]{1,8}+";
    private static final Pattern LABELED = Pattern.compile("(?iu)\\b" + CUE + "\\b" + LINK
            + "(" + NUMERIC + "|" + PORTUGUESE + "|" + ENGLISH + ")(?=T\\d{2}:|(?![\\p{L}\\d]))");

    @Override
    public List<Hit> detect(String text) {
        return LABELED.matcher(text).results()
                .map(match -> new Hit("DATE_OF_BIRTH", match.start(1), match.end(1))).toList();
    }
}

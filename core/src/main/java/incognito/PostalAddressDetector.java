package incognito;

import java.util.List;
import java.util.regex.Pattern;

final class PostalAddressDetector implements Detector {

    private static final String SPACE = "\\h{0,4}+";
    private static final String BREAK = "\\h{1,4}+";
    private static final String COMMA = SPACE + "," + SPACE;
    private static final String WORD = "[\\p{L}\\p{M}'’-]{1,36}+";
    private static final String LOCATION = WORD + "(?:" + BREAK + WORD + "){0,5}";
    private static final String HOUSE = "\\d(?:" + SPACE + "\\d){0,5}+";
    private static final String STREET = "(?:rua|avenida|alameda|travessa|praça|estrada|rodovia|viela|beco|largo|"
            + "av\\.|tv\\.)" + BREAK + LOCATION;
    private static final String ROAD = "(?:Street|Avenue|Boulevard|Road|Drive|Place|Court|Lane|Way|Terrace|Highway|"
            + "Crescent|Mews|Walk|Row|Quay|Close|Square|Parkway|Circle|Trail|St|Ave|Blvd|Rd|Dr|Ln|Ct|Cir)";
    private static final String OTHER_ROAD = "(?:Loop|Arcade|Rise|Wharf|Bend|Grove|Heights|Ridge|View|Crossing|"
            + "Run|Point|Gardens|Green|Cove|Glen|Landing|Pointe|Hollow|Pass|Pkwy|Trl|Ter)";
    private static final String NUMBER = "(?:(?:n[º°o.]?|lote|quadra|qd\\.?)" + SPACE + ")?(?:"
            + HOUSE + "(?:-?[a-z])?|s/n)";
    private static final String UNIT = "(?:(?:" + COMMA + "|" + BREAK + ")"
            + "(?:apto?|ap|apartamento|casa|bloco|bl|sala|lote|quadra|qd|flat|suite|unit)\\.?" + BREAK
            + "#?(?:\\d{1,6}[a-z]?|[a-z]\\d{0,5})\\b){0,3}(?:" + COMMA + "fundos\\b)?";
    private static final String US_SUFFIX = COMMA + LOCATION + COMMA + "[A-Z]{2}" + BREAK + "\\d{5}(?:-\\d{4})?";
    private static final String US_STREET = HOUSE + "[½¼¾]?" + BREAK + "(?:[NSEW]\\." + BREAK + ")?"
            + "(?!(?:seconds?|minutes?|hours?|miles?|percent)" + BREAK + ")" + LOCATION + BREAK
            + "(?:(?:" + ROAD + "|(?-i:(?=\\p{Lu}))" + OTHER_ROAD + ")\\b(?:\\.(?=\\h{0,4},))?"
            + UNIT + "(?:" + US_SUFFIX + ")?|" + OTHER_ROAD + "\\.?" + UNIT + US_SUFFIX + ")";
    private static final String BR_SUFFIX = "(?:" + COMMA + LOCATION + "){1,2}" + SPACE + "[-/]" + SPACE
            + "[A-Z]{2}(?:" + COMMA + "\\d{5}-?\\d{3})?";
    private static final String NEIGHBORHOOD = COMMA + "(?:Vila|Jardim|Bairro|Parque)"
            + "(?:" + BREAK + "(?:d[aeo]s?" + BREAK + ")?(?-i:\\p{Lu})[\\p{L}\\p{M}’-]{1,35}+){1,4}";
    private static final Pattern DELIVERY = Pattern.compile("(?iu)(?<![\\p{L}\\d])(?:"
            + STREET + "(?:" + COMMA + "|" + BREAK + ")" + NUMBER + UNIT
            + "(?:" + BR_SUFFIX + "|" + US_SUFFIX + "|" + NEIGHBORHOOD + ")?"
            + "|" + US_STREET
            + ")(?![\\p{L}\\d])|(?<!\\d)(?<cep>\\d{5}" + SPACE + "-" + SPACE + "\\d{3})(?!\\d)");

    static boolean isStreet(String text, int start, int end) {
        var delivery = DELIVERY.matcher(text).region(start, end);
        return delivery.matches() && delivery.start("cep") < 0;
    }

    @Override
    public List<Hit> detect(String text) {
        return DELIVERY.matcher(text).results()
                .map(match -> new Hit(match.start("cep") >= 0 ? "CEP" : "ADDRESS", match.start(), match.end())).toList();
    }
}

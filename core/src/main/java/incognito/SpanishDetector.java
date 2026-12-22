package incognito;

import java.util.List;
import java.util.regex.Pattern;

/** Optional rules for Spanish forms and common declarations. */
final class SpanishDetector implements Detector {

    static final Detector INSTANCE = new SpanishDetector();

    private static final String SPACE = "\\h{0,4}+";
    private static final String GAP = "\\h{1,4}+";
    private static final String JOIN = "(?:[-_]|" + GAP + ")?";
    private static final String START = "(?<![\\p{L}\\p{M}\\p{N}_])";
    private static final String END = "(?![\\p{L}\\p{M}\\p{N}_@]|[.-][\\p{L}\\p{N}])";
    private static final String FIELD = "[\"']?" + SPACE + "[:=>]" + SPACE + "[\"'“‘]?";
    private static final String LINK = "(?:(?:es|el|es el)" + GAP + "|(?:n[úu]mero|n\\.?[º°]|no\\.?)" + SPACE + "[:=]?)?";
    private static final String VALUE = "(?:" + FIELD + "|" + GAP + LINK + ")#?" + SPACE;

    // A label scopes each format. In particular, a bare serial ending in a letter is not enough.
    private static final String DNI = "(?:d\\.?n\\.?i\\.?|documento nacional de identidad)";
    private static final String EIGHT = "(?:\\d{8}|\\d{2}\\.\\d{3}\\.\\d{3})";
    private static final String NIE = "[xyz][- ]?\\d{7}[- ]?[a-z]";
    private static final String CEDULA = "c[ée]dula(?: de (?:ciudadan[íi]a|identidad|extranjer[íi]a))?";
    private static final String CEDULA_NUMBER = "(?:\\d{6,11}|\\d{1,3}(?:\\.\\d{3}){2,3})";

    private static final String MONTH = "(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|sep?tiembre|"
            + "octubre|noviembre|diciembre)";
    private static final String BIRTH = "(?:fecha" + JOIN + "(?:de" + JOIN + ")?nacimiento|nacimiento|nac[íi]|naci[óo]|nacid[oa])";
    private static final String WRITTEN_DATE = "\\d{1,2}" + GAP + "de" + GAP + MONTH + GAP + "del?" + GAP + "\\d{4}";

    private static final String NAME = "(?:nombres?(?:" + JOIN + "(?:completos?|y" + JOIN + "apellidos?"
            + "|del" + JOIN + "(?:cliente|paciente|titular|solicitante)))?|apellidos?(?:" + JOIN + "[pm]aterno)?)";
    private static final String INTRO = "(?:me" + GAP + "llamo|mi" + GAP + NAME + GAP + "es)";
    private static final String PHONE = "(?:tel[ée]fono(?: (?:m[óo]vil|fijo|de contacto))?|m[óo]vil|celular|tel\\.?|whatsapp"
            + "|ll[áa]ma(?:me|nos)? al|llamar al)";
    // A copied form may have lost its line breaks. Never consume the next label as a surname.
    private static final String NEXT_LABEL = "(?:(?:" + NAME + "|" + BIRTH + "|" + PHONE + "|correo electr[óo]nico"
            + "|direcci[óo]n de env[íi]o)" + FIELD + "|(?:DNI|NIF|NIE|RFC|CURP|RUT|CUIT|CUIL)\\b)";
    private static final String PERSON_PART = "(?!" + NEXT_LABEL + ")(?!(?:pendiente|desconocid[oa]|no|sin|null)\\b)"
            + "(?-i:(?:\\p{Lu}\\.?" + GAP + "){0,2}" + NameFields.NAME_PART + ")"
            + "(?![+%]|" + SPACE + "[:=])" + END;
    private static final String PARTICLE = "(?:(?:del|de(?:" + GAP + "l[ao]s?)?)" + GAP + ")?";
    private static final String PERSON = PARTICLE + PERSON_PART + "(?:" + GAP + PARTICLE + PERSON_PART + "){0,5}";

    // Require a named street or a numbered street with a # marker, then a house number.
    private static final String STREET = "(?:(?:calle|avenida|av\\.?|paseo|plaza|camino|carrera|pasaje)" + GAP + "|c/" + SPACE + ")";
    private static final String PLACE = PARTICLE + "(?-i:" + NameFields.NAME_PART + ")(?:" + GAP
            + PARTICLE + "(?-i:" + NameFields.NAME_PART + ")){0,5}";
    private static final String SEPARATOR = "(?:" + SPACE + "," + SPACE + "|" + GAP + ")";
    private static final String HOUSE = "(?:#|n\\.?[º°]|n[úu]mero)?" + SPACE + "\\d{1,6}(?:-\\d{1,5}|[a-z])?";
    private static final String UNIT = "(?:" + SEPARATOR + "(?:(?:piso|puerta|depto|apto|apartamento|interior)"
            + "\\.?" + GAP + "(?:\\d{1,4}[a-z]?|[a-z])|\\d{1,2}\\.?[ºª°]" + SPACE + "[a-z])\\b){0,2}";
    private static final String ADDRESS = STREET + "(?:" + PLACE + "|\\d{1,3}[a-z]?(?=" + GAP + "#))"
            + SEPARATOR + HOUSE + UNIT + "(?:," + SPACE + "\\d{5}" + GAP + PLACE + ")?";

    // National numbers need a phone cue. A recognized international prefix supplies its own context.
    private static final String PHONE_SEP = "[.\\h-]?";
    private static final String NATIONAL = "(?:\\(\\d{2,4}\\)" + PHONE_SEP + ")?\\d(?:" + PHONE_SEP + "\\d){5,10}+";
    private static final Pattern NUMBERS = Pattern.compile("(?iu)" + START
            + "(?:(?<country>\\+(?:34|50[2-7]|51|52|53|54|56|57|58|59[1358]))"
            + PHONE_SEP + "|" + PHONE + VALUE + ")(?<national>" + NATIONAL + ")" + END);

    private static final Detector RULES = Detector.combine(
            // A lower-case conjunction ("DNI 00000000 y ...") must stay outside the value.
            field("DOCUMENT", DNI, "(?:" + EIGHT + "(?:-?[a-z]| (?-i:[A-Z]))?|\\d{7})"),
            field("DOCUMENT", "n\\.?i\\.?f\\.?", "(?:" + EIGHT + "[- ]?[a-z]|" + NIE + ")"),
            field("DOCUMENT", "n\\.?i\\.?e\\.?", NIE),
            field("DOCUMENT", CEDULA, CEDULA_NUMBER),
            field("DOCUMENT", "ru[tn]", "(?:\\d{7,8}|\\d{1,2}\\.\\d{3}\\.\\d{3})-?[\\dk]"),
            field("DOCUMENT", "cui[tl]", "\\d{2}-?\\d{8}-?\\d"),
            field("DOCUMENT", "curp", "[a-z]{4}\\d{6}[hm][a-z]{5}[a-z0-9]\\d"),
            field("DOCUMENT", "rfc", "[a-zñ&]{3,4}\\d{6}[a-z0-9]{3}"),
            field("PASSPORT", "pasaporte", "(?:[a-z]{1,3}-?\\d{5,9}|\\d{6,10})"),
            field("DATE_OF_BIRTH", BIRTH, "(?:" + BirthDateDetector.NUMERIC + "|" + WRITTEN_DATE + ")"),
            match("PERSON", "(?:" + NAME + FIELD + "|" + INTRO + GAP + "[\"'“‘]?)(" + PERSON + ")"),
            match("ADDRESS", "(" + ADDRESS + ")" + END),
            SpanishDetector::phones);

    private static Detector field(String type, String cue, String value) {
        return match(type, "(?:" + cue + ")" + VALUE + "(" + value + ")" + END);
    }

    private static Detector match(String type, String expression) {
        return new RegexDetector(type, Pattern.compile("(?iu)" + START + expression), 1);
    }

    private static List<Hit> phones(String text) {
        return NUMBERS.matcher(text).results().filter(match -> {
            int digits = (int) match.group("national").chars().filter(Character::isDigit).count();
            return switch (match.group("country")) {
                case null -> digits >= 8 && digits <= 11;
                case "+53", "+502", "+503", "+504", "+505", "+506", "+507", "+591", "+598" -> digits == 8;
                case "+34", "+51", "+56", "+593", "+595" -> digits == 9;
                case "+54" -> digits == 10 || digits == 11;
                default -> digits == 10;
            };
        }).map(match -> new Hit("PHONE", match.start("country") < 0 ? match.start("national") : match.start(),
                match.end())).toList();
    }

    @Override
    public List<Hit> detect(String text) {
        return DetectionText.detect(text, RULES);
    }
}

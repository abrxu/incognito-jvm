package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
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
    private static final String AFTER_VERB = "(?:" + FIELD + "|" + GAP + "[\"'“‘]?)";
    // A vowel may carry a combining acute accent. Match it in place to preserve UTF-16 offsets.
    private static final String A = "(?:á|a\\x{301}?)";
    private static final String E = "(?:é|e\\x{301}?)";
    private static final String I = "(?:í|i\\x{301}?)";
    private static final String O = "(?:ó|o\\x{301}?)";
    private static final String U = "(?:ú|u\\x{301}?)";
    private static final String LINK = "(?:(?:es el|es|el)" + AFTER_VERB
            + "|(?:n" + U + "mero|n\\.?[º°]|no\\.?)" + SPACE + "[:=]?)?";
    private static final String VALUE = "(?:" + FIELD + "|" + GAP + LINK + ")#?" + SPACE;
    private static final String WORD_END = "(?![\\p{L}\\p{M}\\p{N}_])";

    // A label scopes each format. In particular, a bare serial ending in a letter is not enough.
    private static final String DNI = "(?:d\\.?n\\.?i\\.?|documento nacional de identidad)";
    private static final String EIGHT = "(?:\\d{8}|\\d{2}\\.\\d{3}\\.\\d{3})";
    private static final String RFC_LETTER = "(?:[a-zñ&]|n\\x{303})";
    private static final String NIE = "[xyz][- ]?\\d{7}[- ]?[a-z]";
    private static final String CEDULA = "c" + E + "dula(?: de (?:ciudadan" + I + "a"
            + "|identidad|extranjer" + I + "a))?";
    private static final String CEDULA_NUMBER = "(?:\\d{6,11}|\\d{1,3}(?:\\.\\d{3}){2,3})";

    private static final String MONTH = "(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|sep?tiembre|"
            + "octubre|noviembre|diciembre)";
    private static final String BIRTH = "(?:fecha" + JOIN + "(?:de" + JOIN + ")?nacimiento"
            + "|nacimiento|nac" + I + "|naci" + O + "|nacid[oa])";
    private static final String WRITTEN_DATE = "\\d{1,2}" + GAP + "de" + GAP + MONTH + GAP + "del?" + GAP + "\\d{4}";

    private static final String NAME = "(?:nombres?(?:" + JOIN + "(?:completos?|y" + JOIN + "apellidos?"
            + "|del" + JOIN + "(?:cliente|paciente|titular|solicitante)))?|apellidos?(?:" + JOIN + "[pm]aterno)?)";
    private static final String INTRO = "(?:me" + GAP + "llamo|mi" + GAP + NAME + GAP + "es)";
    private static final String PHONE = "(?:tel" + E + "fono(?: (?:m" + O + "vil|fijo|de contacto))?"
            + "|m" + O + "vil|celular|tel\\.?|whatsapp"
            + "|ll" + A + "ma(?:me|nos)? al|llamar al)";

    // In copied forms a number label may follow a name or city with no line break.
    // Require a field separator or a plausible value after it so "Rut" remains a possible name.
    private static final String NUMBER_LABEL = "(?:" + BIRTH + "|" + PHONE + "|" + CEDULA + "|" + DNI
            + "|n\\.?i\\.?[fe]\\.?|pasaporte|rfc|curp|ru[tn]|cui[tl])";
    private static final String NEXT_LABEL = "(?:(?:" + NAME + "|correo electr" + O + "nico"
            + "|direcci" + O + "n de env" + I + "o)" + FIELD
            + "|" + NUMBER_LABEL + "(?:" + FIELD + "|" + VALUE + "(?=[(+\\d]|" + RFC_LETTER + "{1,4}[- ]?\\d)))";
    private static final String PART_END = "(?:(?=\\." + NEXT_LABEL + ")|(?![+%]|" + SPACE + "[:=])" + END + ")";
    // Reject the whole file name before a name match can stop just short of the extension.
    private static final String FILE = "(?-i:(?:" + NameFields.NAME_PART + GAP + "){1,5}" + NameFields.NAME_PART + ")"
            + "\\.(?!" + NEXT_LABEL + ")[a-z0-9]{2,5}" + END;
    private static final String PARTICLE = "(?:(?:del|de(?:" + GAP + "l[ao]s?)?)" + GAP + ")?";

    // Require a named street or a numbered street with a # marker, then a house number.
    private static final String STREET = "(?:(?:calle|avenida|av\\.?|paseo|plaza|camino|carrera|pasaje)"
            + GAP + "|c/" + SPACE + ")";
    // The house number delimits the street. Only a trailing city needs the next-field check.
    private static final String STREET_PART = PARTICLE + "(?-i:" + NameFields.NAME_PART + ")";
    private static final String STREET_NAME = STREET_PART + "(?:" + GAP + STREET_PART + "){0,5}";
    private static final String CITY_PART = "(?!" + NEXT_LABEL + ")" + STREET_PART + PART_END;
    private static final String CITY = CITY_PART + "(?:" + GAP + CITY_PART + "){0,5}";
    private static final String SEPARATOR = "(?:" + SPACE + "," + SPACE + "|" + GAP + ")";
    private static final String HOUSE = "(?:#|n\\.?[º°]|n" + U + "mero)?" + SPACE + "\\d{1,6}(?:-\\d{1,5}|[a-z])?";
    private static final String DISTANCE = SPACE + "(?:k|km|m|kil" + O + "metros?|metros?|millas?)" + WORD_END;
    private static final String UNIT = "(?:" + SEPARATOR + "(?:(?:piso|puerta|depto|apto|apartamento|interior)"
            + "\\.?" + GAP + "(?:\\d{1,4}[a-z]?|[a-z])|\\d{1,2}\\.?[ºª°]" + SPACE + "[a-z])\\b){0,2}";
    private static final String ADDRESS = STREET + "(?:" + STREET_NAME + "|\\d{1,3}[a-z]?(?=" + GAP + "#))"
            + SEPARATOR + HOUSE + "(?!" + DISTANCE + ")" + UNIT + "(?:," + SPACE + "\\d{5}" + GAP + CITY + ")?";

    private static final String ROLE = "(?:client[ea]|titular(?:" + JOIN + "de" + JOIN + "la" + JOIN + "cuenta)?"
            + "|paciente|solicitante|beneficiari[oa]|pasajer[oa]"
            + "|destinatari[oa]|remitente|asesora?|agente|representante" + JOIN + "legal"
            + "|persona" + JOIN + "de" + JOIN + "contacto)";
    // A role can end a public label such as "Referencia de cliente" or "Servicio al cliente".
    private static final String PERSON_FIELD = "(?:" + NAME + "|(?:primer|segundo)" + JOIN + "(?:nombre|apellido)"
            + "|nombres?(?:" + JOIN + "completos?)?" + JOIN + "(?:del|de(?:" + JOIN + "la)?)"
            + JOIN + "(?:" + ROLE + "|contacto)"
            + "|(?<!(?:del?|al)" + GAP + ")(?:" + ROLE + "|contacto|firma)|(?:atendid[oa]|firmado)" + JOIN + "por)";
    private static final String SPEAKER = "(?:" + INTRO + "|" + ROLE + GAP + "(?:se llama|es)"
            + "|(?:te|les?|nos)" + GAP + "(?:atiende|escribe|habla|saluda)|me" + GAP + "atendi" + O + ")";
    private static final String SIGN_OFF = "(?:atentamente|atte\\.?|cordialmente|saludos(?: cordiales)?|un saludo|gracias)"
            + SPACE + "(?:[,:]" + GAP + "|[,:]?" + SPACE + "\\R" + SPACE + ")";
    private static final String COURTESY = "(?:sr(?:a|ta)?\\.?|señor(?:a|ita)?)";
    private static final String TITLE = "(?:(?:(?:el|la)" + GAP + ")?(?:" + COURTESY + "|dra?\\.?|don|doña|dña\\.)"
            + GAP + ")?+";
    private static final String OTHER_CUE = "(?:(?:soy|a nombre de|a la atenci" + O + "n de|firmado por|fdo\\.?"
            + "|(?:habl|contact)" + E + " con|(?<!" + STREET + "(?:de" + GAP + ")?)(?:el|la)" + GAP + COURTESY
            + ")" + AFTER_VERB + "|" + SIGN_OFF + ")";

    // Stop at fields, references and street names without changing how cities end.
    private static final String NEXT_PERSON_FIELD = "(?:" + PERSON_FIELD + "|" + PHONE + ")" + FIELD
            + "|(?:ref|referencia|pedido|lote|folio|ticket|caso|c" + O + "digo|correo|e-?mail|direcci" + O + "n|domicilio)"
            + WORD_END + "|" + STREET + "(?=" + PARTICLE + "(?-i:\\p{Lu})|\\d)";
    private static final String NOT_PERSON = "(?:pendiente|desconocid[oa]|no|sin|null|por|ver|escrib(?:[ae]|ir)"
            + "|introduzca|introducir|ingres(?:e|ar)|indique|complet(?:e|ar)|rellen(?:e|ar)|el|la|un[ao]?"
            + "|cliente|usuario|plan|producto|empresa|equipo|servicio|soporte|atenci" + O + "n"
            + "|(?:mesa|centro) de ayuda|firma digital)" + WORD_END;
    private static final String INITIALS = "(?-i:(?:\\p{Lu}\\p{M}{0,3}(?:\\." + SPACE + "|" + GAP + ")){1,2}+)";
    private static final String PERSON_PART = "(?!" + NEXT_LABEL + "|" + NEXT_PERSON_FIELD + "|" + NOT_PERSON + ")"
            + PARTICLE + "(?-i:" + NameFields.NAME_PART + ")" + PART_END;
    // A suffix such as "S. A." can instead be two initials before a surname.
    private static final String COMPANY = "(?:s\\.?\\h?[al]|sas|srl|ltda)\\.?+" + WORD_END
            + "(?!" + GAP + "(?-i:\\p{Lu}))";
    private static final Pattern PERSON = Pattern.compile("(?iu)" + START
            + "(?:" + PERSON_FIELD + FIELD + "|" + SPEAKER + AFTER_VERB
            + "|(?<other>" + OTHER_CUE + ")(?!del?" + GAP + "))"
            + TITLE + "(?!" + FILE + ")(?<name>(?<initial>" + INITIALS + ")?+" + PERSON_PART
            + "(?<more>" + GAP + "(?!" + COMPANY + ")(?:" + INITIALS + ")?+" + PERSON_PART + "){0,5}+)"
            + "(?!,?" + GAP + COMPANY + ")");

    private static List<Hit> people(String text) {
        var matches = PERSON.matcher(text);
        var names = new ArrayList<Hit>();
        while (matches.find()) {
            // "Soy" and sign-offs can introduce roles and teams. Require a second part or initial.
            if (matches.start("other") >= 0 && matches.start("initial") < 0 && matches.start("more") < 0) {
                continue;
            }
            names.add(new Hit("PERSON", matches.start("name"), matches.end("name")));
        }
        return names;
    }

    // National numbers need a phone cue. A recognized international prefix supplies its own context.
    private static final String PHONE_SEP = "[.\\h-]?";

    // Stop before a separate time or date only once a complete phone number is available.
    // A slash directly after the number can introduce another phone or an availability note.
    private static final String SCHEDULE = GAP + "(?:\\d{1,2}:\\d{2}|\\d{1,2}/"
            + "(?!\\d(?:" + PHONE_SEP + "\\d){7})(?:\\d|0\\d|1[0-2])" + WORD_END + ")";
    private static final String LOCAL_PHONE = national(8, 11);

    private static String national(int min, int max) {
        var formats = new StringJoiner("|", "(?:", ")");
        formats.add(digitSequence(min, max));
        for (int area = 2; area <= 4; area++) {
            formats.add("\\(\\d{" + area + "}\\)" + PHONE_SEP + digitSequence(min - area, max - area));
        }
        return formats.toString();
    }

    private static String digitSequence(int min, int max) {
        String required = "\\d(?:" + PHONE_SEP + "\\d){" + (min - 1) + "}";
        return min == max ? required : required + "(?:(?!" + SCHEDULE + ")" + PHONE_SEP + "\\d){0," + (max - min) + "}";
    }

    private static Detector international(String prefixes, String number) {
        return match("PHONE", "(\\+(?:" + prefixes + ")" + PHONE_SEP + number + ")" + END);
    }

    private static final Detector RULES = Detector.combine(
            // A lower-case conjunction ("DNI 00000000 y ...") must stay outside the value.
            field("DOCUMENT", DNI, "(?:" + EIGHT + "(?:-?[a-z]| (?-i:[A-Z]))?|\\d{7})"),
            field("DOCUMENT", "n\\.?i\\.?f\\.?", "(?:" + EIGHT + "[- ]?[a-z]|" + NIE + ")"),
            field("DOCUMENT", "n\\.?i\\.?e\\.?", NIE),
            field("DOCUMENT", CEDULA, CEDULA_NUMBER),
            field("DOCUMENT", "ru[tn]", "(?:\\d{7,8}|\\d{1,2}\\.\\d{3}\\.\\d{3})-?[\\dk]"),
            field("DOCUMENT", "cui[tl]", "\\d{2}-?\\d{8}-?\\d"),
            field("DOCUMENT", "curp", "[a-z]{4}\\d{6}[hm][a-z]{5}[a-z0-9]\\d"),
            field("DOCUMENT", "rfc", RFC_LETTER + "{3,4}\\d{6}[a-z0-9]{3}"),
            field("PASSPORT", "pasaporte", "(?:[a-z]{1,3}-?\\d{5,9}|\\d{6,10})"),
            field("DATE_OF_BIRTH", BIRTH, "(?:" + BirthDateDetector.NUMERIC + "|" + WRITTEN_DATE + ")"),
            SpanishDetector::people,
            match("ADDRESS", "(" + ADDRESS + ")" + END),
            international("53|50[2-7]|591|598", national(8, 8)),
            international("34|51|56|593|595", national(9, 9)),
            international("52|57|58", national(10, 10)),
            international("54", national(10, 11)),
            field("PHONE", PHONE, LOCAL_PHONE),
            match("PHONE", PHONE + VALUE + LOCAL_PHONE + SPACE + "/" + SPACE + "(" + LOCAL_PHONE + ")" + END));

    private static Detector field(String type, String cue, String value) {
        return match(type, "(?:" + cue + ")" + VALUE + "(" + value + ")" + END);
    }

    private static Detector match(String type, String expression) {
        return new RegexDetector(type, Pattern.compile("(?iu)" + START + expression), 1);
    }

    @Override
    public List<Hit> detect(String text) {
        return DetectionText.detect(text, RULES);
    }
}

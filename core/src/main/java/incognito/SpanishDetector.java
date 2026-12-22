package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Optional rules for Spanish forms and common declarations. */
final class SpanishDetector implements Detector {

    static final Detector INSTANCE = new SpanishDetector();

    // Compose shared alternatives once. Inlining the complete label set at each use can
    // exceed the class-file limit for a single UTF-8 constant.
    private static String alternatives(String... choices) {
        return "(?:" + String.join("|", choices) + ")";
    }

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
    private static final String LINK = "(?:(?:es el|es|el|qued" + O + "(?: como)?)" + AFTER_VERB
            + "|(?:n" + U + "mero|n\\.?[º°]|no\\.?)" + SPACE + "[:=]?)?";
    private static final String VALUE = "(?:" + FIELD + "|" + GAP + LINK + ")#?" + SPACE;
    private static final String WORD_END = "(?![\\p{L}\\p{M}\\p{N}_])";

    // A label scopes each format. In particular, a bare serial ending in a letter is not enough.
    private static final String DNI = "(?:d\\.?n\\.?i\\.?|documento nacional de identidad)";
    private static final String RFC_LETTER = "(?:[a-zñ&]|n\\x{303})";
    private static final String CEDULA = "c" + E + "dula(?: de (?:ciudadan" + I + "a"
            + "|identidad|extranjer" + I + "a))?";

    // Keep masks inside the protected span. A number must still expose at least one digit.
    private static final String DIGIT = "[\\dx*•]";
    private static final String LETTER = "[a-z*•]";
    private static final String EIGHT = "(?:" + DIGIT + "{8}|" + DIGIT + "{2}(?:[.\\h]" + DIGIT + "{3}){2})";
    private static final String NIE = "[xyz][- ]?" + DIGIT + "{7}[- ]?" + LETTER;
    private static final String MARK = "(?:n" + U + "m(?:ero)?\\.?|nro\\.?|n\\.?[º°]|no\\.?)";
    private static final String NUMBER_OF = MARK + JOIN + "(?:de" + JOIN + ")?";
    private static final String HOLDER_OF = GAP + "(?:del|de" + GAP + "la)" + GAP;
    private static final String HOLDER = HOLDER_OF
            + alternatives("titular(?:" + GAP + "de(?:" + GAP + "la)?" + GAP + "cuenta)?", "solicitante", "paciente",
                    "client[ea]", "beneficiari[oa]", "asegurad[oa]", "compareciente", "menor", "niñ[oa]");
    private static final String OPTIONAL_HOLDER = "(?:" + HOLDER + ")?";

    // Both "RUN chileno del paciente" and "RUN del paciente chileno" retain the RUN format.
    private static String qualified(String label, String nationality) {
        String country = GAP + nationality;
        return label + "(?:" + country + OPTIONAL_HOLDER + "|" + HOLDER + "(?:" + country + ")?)?";
    }

    private static final String DNI_LABEL = qualified(DNI, "(?:argentin[oa]|espa[ñn]ola?)")
            + "(?:" + SPACE + "/" + SPACE + "nie)?(?:," + GAP + "el)?";
    private static final String DNI_DETAIL = "(?:" + GAP + "del?(?:" + GAP + "la)?" + GAP + "\\p{L}{2,32}+){0,2}";
    private static final String PERUVIAN_DNI = DNI + JOIN + "peruano" + OPTIONAL_HOLDER;
    private static final String ECUADORIAN_CEDULA = "c" + E + "dula" + JOIN + "ecuatoriana"
            + "(?: de (?:ciudadan" + I + "a|identidad))?" + OPTIONAL_HOLDER;
    private static final String RFC = "rfc(?:" + JOIN + "(?:del|de(?:" + JOIN + "la)?)" + JOIN
            + "(?:titular|solicitante|client[ea]))?";
    private static final String RUT = qualified("r\\.?u\\.?[tn]\\.?", "chilen[oa]");
    private static final String RUT_VALUE = "(?:" + DIGIT + "{7,8}|" + DIGIT
            + "{1,2}(?:\\." + DIGIT + "{3}){2})-?[\\dkx*•]";
    // "Rut del Niño" may be a name followed by a bare number. A formatted RUT
    // or explicit field separator still ends the name, regardless of letter case.
    private static final String RUT_NAME = "(?-i:Rut|RUT)" + HOLDER_OF + "(?-i:" + NameFields.NAME_PART + ")"
            + GAP + DIGIT + "{1,9}+" + WORD_END + "(?![.-]" + DIGIT + "|-k)";
    private static final String CUIT = "c\\.?u\\.?i\\.?[tl]\\.?";
    private static final String ELECTOR = "clave" + JOIN + "de" + JOIN + "elector(?:" + JOIN + "mexicana)?";
    private static final String ELECTOR_NUMBER = LETTER + "{6}" + DIGIT + "{8}[hmx*•]" + DIGIT + "{3}";
    private static final String RUC = "r\\.?u\\.?c\\.?(?: de persona natural)?";
    private static final String CEDULA_LABEL = qualified("(?:" + CEDULA + "|c\\.?[ci]\\.?|c" + E + "dula" + JOIN
            + "de" + JOIN + "(?:ciudadan" + I + "a|identidad|extranjer" + I + "a)"
            + "|documento de identidad|" + NUMBER_OF + "documento)", "uruguaya");
    private static final String CEDULA_NUMBER = "(?:[ve]-?)?(?:" + DIGIT + "{1,3}(?:[.\\h]" + DIGIT
            + "{3}){2,3}(?:-" + DIGIT + ")?|" + DIGIT + "{3}-" + DIGIT + "{7}-" + DIGIT + "|" + DIGIT + "{6,11})";
    private static final String PRESENTED = GAP + "presentado en (?:el |la )?(?:registro|recepci" + O
            + "n|ventanilla|frontera|aduana)(?: del \\p{L}{2,32}+)?";
    private static final String PASSPORT_CUE = "(?:" + NUMBER_OF + ")?pasaporte(?:" + PRESENTED + ")?"
            + "(?: (?:nuevo|anterior|espa[ñn]ol|chileno|argentino|mexicano|peruano|colombiano))?"
            + "(?:\\." + GAP + "el n" + U + "mero correcto es)?";
    private static final String PASSPORT = "(?:" + LETTER + "{1,3}-?" + DIGIT + "{5,9}|(?-i:[A-Z]{1,3})"
            + GAP + DIGIT + "{5,9}|" + DIGIT + "{6,10})";
    private static final String NUMBER_VALUE = "(?:" + VALUE + "(?:" + MARK + SPACE + "[:=#]?" + SPACE
            + ")?|#" + SPACE + ")";

    // On printed forms the caption can follow a value. Anchor to a line or table cell,
    // so a reference or appointment before a new field cannot become its value.
    private static final String CELL_START = "(?:^|(?<=[|;\\v]))" + SPACE;
    private static final String CELL_END = "(?=\\.?" + SPACE + "(?:$|[|;\\v]))";

    private static final String MONTH = "(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|sep?tiembre|"
            + "octubre|noviembre|diciembre)";
    private static final String BIRTH_VERB = "(?:nac" + I + "|naci" + O + ")";
    private static final String BIRTH_FIELD = "(?:fecha" + JOIN + "|f\\." + SPACE + ")(?:de" + JOIN
            + ")?(?:nacimiento|nac\\.?)";
    private static final String DATE_HINT = "(?:" + GAP + "(?:dd/mm/aaaa|dd-mm-aaaa|dd\\.mm\\.aaaa|aaaa-mm-dd"
            + "|d" + I + "a/mes/año|año/mes/d" + I + "a))?";
    // "Nac." can also mean "nacional", as in "entrega nac. 02/05/2026".
    private static final String BIRTH_NOUN = alternatives("(?:" + BIRTH_FIELD + "|nacimiento)" + OPTIONAL_HOLDER,
            "nac\\." + HOLDER) + DATE_HINT;
    private static final String BIRTH = alternatives(BIRTH_NOUN, BIRTH_VERB, "nacid[oa]",
            CELL_START + "nac\\.(?=" + FIELD + ")");
    private static final String FILLED_BIRTH = BIRTH_FIELD + "[»”\"']" + GAP
            + "(?:puse|anot" + E + "|escrib" + I + "|indiqu" + E + ")(?:" + GAP + "el)?" + AFTER_VERB;
    private static final String WRITTEN_DATE = "(?:\\d{1,2}|primero)" + GAP + "de" + GAP + MONTH
            + GAP + "(?:del?" + GAP + "\\d{4}|del" + GAP + "\\d{2})";
    // A short reply must directly follow the birth question, with no intervening appointment or delivery.
    private static final String ANSWER = "(?:" + GAP + "(?:la|el)" + GAP + "(?:beb[éea]|niñ[ao]|paciente))?"
            + "[?.]" + SPACE + "[—–-]?" + SPACE + "(?:fue" + GAP + ")?el" + GAP;
    private static final String BIRTH_LABEL = "(?:" + BIRTH_VERB + ANSWER + "|" + FILLED_BIRTH + "|" + BIRTH
            + "(?:" + GAP + "corregida|,?" + GAP + "(?:debe|tendr" + I + "a que) decir)?" + VALUE + ")";

    private static final String BIRTH_DATE = "(" + BirthDateDetector.NUMERIC + "|" + WRITTEN_DATE + ")";

    private static final String NAME = "(?:nombres?(?:" + JOIN + "(?:completos?|y" + JOIN + "apellidos?"
            + "|del" + JOIN + "(?:cliente|paciente|titular|solicitante)))?|apellidos?(?:" + JOIN + "[pm]aterno)?)";
    private static final String INTRO = "(?:me" + GAP + "llamo|mi" + GAP + NAME + GAP + "es)";
    private static final String HOME_PHONE = "de la vivienda(?: en (?-i:" + NameFields.NAME_PART + ")(?=" + FIELD + "))?";
    private static final String PHONE_FIELD = "(?:(?:tel" + E + ")?fono(?:" + JOIN + "(?:m" + O + "vil|celular|de"
            + JOIN + "(?:contacto|casa)|fijo(?:" + GAP + HOME_PHONE + ")?|particular))?"
            + "|celular(?:" + JOIN + "de" + JOIN + "contacto)?|m" + O + "vil|tel\\.?(?:" + GAP + "particular)?)"
            + OPTIONAL_HOLDER;
    private static final String PHONE = "(?:" + PHONE_FIELD + "|whatsapp|(?:mi|el)" + GAP + "fijo"
            + "|mi" + GAP + "n" + U + "mero(?:" + JOIN + "(?:anterior|viejo)"
            + "(?:" + GAP + "era|\\." + GAP + "el nuevo es|,)?)?"
            + "|(?:me" + GAP + "timbre|t" + I + "mbrame)" + GAP + "al"
            + "|ll" + A + "ma(?:me|nos)? al|llamar al)";

    private static final String COMMA = SPACE + "," + SPACE;
    private static final String ROLE = "(?:client[ea]|titular(?:" + JOIN + "(?:de" + JOIN + "la" + JOIN + "cuenta"
            + "|del" + JOIN + "(?:billete|pasaje|contrato|documento)))?"
            + "|acudiente(?:" + JOIN + "principal)?|responsable"
            + "|paciente|solicitante|beneficiari[oa]|pasajer[oa]|viajer[oa]"
            + "|destinatari[oa]|remitente|asesora?|agente|representante" + JOIN + "legal"
            + "|persona" + JOIN + "de" + JOIN + "contacto)";
    private static final String INVERTED_LABEL = "apellidos?" + COMMA + "nombres?";
    private static final String RECEIPT = "recibe";
    // A role can end a public label such as "Referencia de cliente" or "Servicio al cliente".
    private static final String PERSON_FIELD = "(?:" + NAME + "|(?:primer|segundo)" + JOIN + "(?:nombre|apellido)"
            + "|nombres?(?:" + JOIN + "completos?)?" + JOIN + "(?:del|de(?:" + JOIN + "la)?)"
            + JOIN + "(?:" + ROLE + "|contacto)"
            + "|(?<!(?:del?|al)" + GAP + ")(?:" + ROLE + "|contacto|firma(?:" + JOIN + "aclarada)?)"
            + "|(?:atendid[oa]|firmado)" + JOIN + "por)";

    private static final String PHONE_NOUN = "(?:tel" + E + "fono|celular|m" + O + "vil)";
    private static final String CALLBACK = PHONE_NOUN + GAP + "para (?:llamar|contactar|devolver la llamada)";
    private static final String PHONE_LABEL = "(?:" + PHONE + "|" + CALLBACK + "|cel\\.?|tlf(?:no)?\\.?|tel" + E + "f\\.?"
            + "|" + NUMBER_OF + "(?:tel" + E + "fono|contacto)|whatsapp al|marca el"
            + "|(?:ll" + A + "m(?:e|ar(?:me|nos)?)|escr" + I + "beme|cont" + A + "cta(?:r?me)?"
            + "|comun" + I + "cate) (?:al|a))";

    private static final String CAPTION_PLACE = "(?:" + COMMA + "(?-i:" + NameFields.NAME_PART
            + "(?:" + GAP + NameFields.NAME_PART + "){0,2}+))?";
    private static final String PHONE_CAPTION = alternatives(PHONE_NOUN + OPTIONAL_HOLDER, CALLBACK + CAPTION_PLACE);

    // In copied forms a number label may follow a name or city with no line break.
    // Require a field separator or a plausible value after it so "Rut" remains a possible name.
    // A period already ends the previous field, even if the next RUT is truncated by OCR.
    private static final String NUMBER_LABEL = alternatives(PHONE_LABEL, CEDULA_LABEL, ECUADORIAN_CEDULA,
            DNI_LABEL, PERUVIAN_DNI, "n\\.?i\\.?[fe]\\.?", PASSPORT_CUE, RUC, RFC, ELECTOR, "curp", CUIT,
            "(?<=\\.)" + RUT);
    // A different field like "DNI 0..." can start like an RFC. It supplies no evidence for a RUT.
    private static final String NEXT_NUMBER = alternatives(
            NUMBER_LABEL + "(?:" + FIELD + "|" + NUMBER_VALUE
                    + "(?=[(+\\d*•]|xx|" + RFC_LETTER + "{1,4}[- ]?[\\d*•]|" + ELECTOR_NUMBER + "))",
            // The following dot can itself introduce a field. NUMBER_END validates it at extraction.
            RUT + "(?:" + FIELD + "|" + NUMBER_VALUE + "(?=" + RUT_VALUE + WORD_END + "(?![.-]\\d)))");
    private static final String NEXT_BIRTH = alternatives(BIRTH_LABEL + "(?=\\d|primero)", BIRTH + FIELD);
    private static final String ADDRESS_NAME = "(?:direcci" + O + "n(?: de env" + I + "o)?|domicilio)";
    private static final String NEXT_LABEL = alternatives(
            alternatives(PERSON_FIELD, INVERTED_LABEL, RECEIPT, "correo electr" + O + "nico", ADDRESS_NAME) + FIELD,
            NEXT_BIRTH, NEXT_NUMBER);
    private static final String NUMBER_END = WORD_END + "(?:(?![.-][\\p{L}\\p{N}])|(?=\\." + NEXT_LABEL + "))";
    private static final String PART_END = "(?:(?=\\." + NEXT_LABEL + ")|(?![+%]|" + SPACE + "[:=])" + END + ")";
    // Reject the whole file name before a name match can stop just short of the extension.
    private static final String FILE = "(?-i:(?:" + NameFields.NAME_PART + GAP + "){1,5}" + NameFields.NAME_PART + ")"
            + "\\.(?!" + NEXT_LABEL + ")[a-z0-9]{2,5}" + END;
    private static final String PARTICLE = "(?:(?:del|de(?:" + GAP + "l[ao]s?)?)" + GAP + ")?";

    private static final String STREET = "(?:(?:calle|avenida|av(?:da)?\\.?|paseo|plaza|camino|carrera|pasaje"
            + "|cra\\.?|cll\\.?|diagonal|transversal|jir" + O + "n|jr\\.?|bulevar|blvd\\.?|calzada"
            + "|(?<!\\b(?:red|clave|copia|sesi" + O + "n|conexi" + O + "n)" + GAP + ")privada(?=" + GAP + "del?" + GAP + "))"
            + GAP + "|c/" + SPACE + ")";
    private static final String SEPARATOR = "(?:" + COMMA + "|" + GAP + ")";
    private static final String MARKER = "(?:#|n\\.?[º°o]\\.?|n" + U + "m(?:ero|\\.)?)";
    private static final String ADDRESS_BREAK = "(?:observaci" + O + "n(?:es)?|notas?|instrucci" + O + "n(?:es)?"
            + "|turno|por" + GAP + "favor|comentarios?|detalles?|contacto|mensaje|uso" + GAP + "interno"
            + "|referencia|aviso|pedido|informaci" + O + "n|horario|entrega|entregar|dejar|llamar|tocar|no"
            + "|correo|tel" + E + "fono|nombre|fecha|documento|direcci" + O + "n)" + WORD_END;
    private static final String ADDRESS_LABEL = "(?:" + NEXT_LABEL + "|" + ADDRESS_BREAK + ")";

    // A number can start a commemorative name ("25 de Mayo"). Otherwise require an explicit house marker.
    private static final String STREET_PART = PARTICLE + "(?-i:" + NameFields.NAME_PART + ")";
    private static final String DIRECTION = "(?:sur|norte|este|oeste)";
    private static final String NUMBERED_STREET = "\\d{1,3}[a-z]?(?:" + GAP + "bis)?"
            + "(?:" + GAP + DIRECTION + ")?(?=" + SEPARATOR + MARKER + ")";
    private static final String DISTANCE = SPACE + "(?:k|km|m|kil" + O + "metros?|metros?|millas?)" + WORD_END;
    private static final String PLACE_BOUNDARY = "(?:" + SPACE + "(?:$|[.,;!?|\"'”’)}\\]–—]|\\v)|" + GAP + ADDRESS_LABEL + ")";
    private static final String HOUSE = "(?<marker>" + MARKER + SPACE + ")?\\d{1,6}+(?:(?<distance>[km])|[a-z])?"
            + "(?:" + SPACE + "-" + SPACE + "\\d{1,5}+[a-z]?(?:" + GAP + DIRECTION + "(?=" + PLACE_BOUNDARY
            + "))?)?(?:" + GAP + "bis)?" + WORD_END + "(?!" + DISTANCE + ")";
    private static final String UNIT_LABEL = "(?:piso|puerta|bloque|torre|esc(?:alera)?|planta|oficina|casa"
            + "|depto|dpto|departamento|apto|apartamento|int(?:erior)?)";
    private static final String FLOOR = "\\d{1,2}\\.?[ºª°](?:[a-z]|" + GAP + "(?-i:[A-Z])" + WORD_END + ")?+";
    private static final String FIELD_END = "(?:(?=\\." + NEXT_LABEL + ")|" + END + ")";
    private static final String NUMBERED_UNIT = "(?:" + UNIT_LABEL + "\\.?" + GAP + "(?:#" + SPACE + ")?"
            + "(?:" + FLOOR + "|\\d{1,4}(?:-?[a-z])?|[a-z])|bajo" + GAP + "(?:\\d{1,3}|(?-i:[A-Z]))|" + FLOOR + ")";
    // A named tower needs a following apartment or floor. Keep notes about a building outside the value.
    private static final String TOWER_PART = "(?!" + ADDRESS_LABEL + "|" + STREET + "|(?:" + UNIT_LABEL + "|bajo)" + WORD_END
            + ")" + STREET_PART;
    private static final String TOWER = "torre" + GAP + TOWER_PART + "(?:" + GAP + TOWER_PART + "){0,3}+" + SEPARATOR;
    private static final String UNIT = "(?:" + TOWER + ")?" + NUMBERED_UNIT + FIELD_END;
    private static final String BLOCK_LOT = "(?:manzana|mz\\.?)" + GAP + "(?:[a-z](?:-?\\d{1,3})?|\\d{1,3}[a-z]?)"
            + SEPARATOR + "(?:lote|lt\\.?)" + GAP + "(?:" + MARKER + SPACE + ")?\\d{1,4}(?:-?[a-z])?" + WORD_END;
    private static final String STREET_PREFIX = streetPrefix(false);
    private static final String STREET_NUMBER = alternatives("(?:" + MARKER + SPACE + ")?\\d", BLOCK_LOT);
    private static final String NEXT_STREET = STREET_PREFIX + STREET_NUMBER;

    private static final String AREA_LABEL = "(?:barrio|colonia|col|conjunto|urb|urbanizaci" + O + "n|distrito|comuna)";
    private static final String POSTAL_LABEL = "(?:c\\.?" + SPACE + "p\\.?|c" + O + "digo postal)";
    private static final Pattern POSTCODE = Pattern.compile("(?iu)(?:(?<marked>" + SEPARATOR + POSTAL_LABEL
            + SPACE + ")|" + COMMA + ")\\d{4,6}" + FIELD_END);
    private static final String CITY_PART = "(?!" + ADDRESS_LABEL + "|" + STREET + "|" + BLOCK_LOT + "|(?:" + UNIT_LABEL
            + "|" + AREA_LABEL + "|" + POSTAL_LABEL + ")" + WORD_END + ")" + STREET_PART + PART_END;
    private static final String PLACE_NAME = CITY_PART + "(?:" + GAP + CITY_PART + "){0,5}+(?:" + GAP + "d\\.c\\.)?+";
    private static final Pattern PLACE = Pattern.compile("(?iu)" + COMMA
            + "(?!(?:reserva|inventario)" + WORD_END + ")" + PLACE_NAME);
    private static final String NAMED_AREA = AREA_LABEL + "\\.?" + GAP + PLACE_NAME;
    private static final Pattern AREA_PLOT = Pattern.compile("(?iu)" + SEPARATOR + BLOCK_LOT
            + "(?:" + SEPARATOR + UNIT + "){0,4}+" + FIELD_END);
    private static final Pattern NEIGHBORHOOD = Pattern.compile("(?iu)" + SEPARATOR + NAMED_AREA);
    private static final Pattern DISTRICT = Pattern.compile("(?iu)" + SEPARATOR + "distrito" + GAP + PLACE_NAME);
    private static final String ADDRESS_CUE = "(?:" + ADDRESS_NAME
            + "(?:" + FIELD + "|" + GAP + "(?:es" + GAP + ")?)|(?:vivo|resido)" + GAP + "en" + GAP + ")";
    private static final Pattern ADDRESS = Pattern.compile("(?iu)" + START + "(?:"
            + STREET_PREFIX + "(?:" + HOUSE + "(?:" + SEPARATOR + "(?<parcel>" + BLOCK_LOT + "))?|(?<lot>" + BLOCK_LOT + "))"
            + "|(?:" + NAMED_AREA + SEPARATOR + "|(?<cue>" + ADDRESS_CUE + "))?(?<plot>" + BLOCK_LOT + "))"
            + "(?:" + SEPARATOR + UNIT + "){0,4}+" + FIELD_END);
    // A locality may contain a unit or street word, e.g. La Torre or Plaza Mayor.
    private static final String POSTAL_PART = "(?!" + ADDRESS_LABEL + "|" + streetPrefix(true) + STREET_NUMBER
            + ")" + STREET_PART + PART_END;
    private static final Pattern POSTAL_CITY = Pattern.compile("(?iu)" + SEPARATOR + POSTAL_PART
            + "(?:" + GAP + POSTAL_PART + "){0,5}+(?:" + GAP + "d\\.c\\.)?+");
    private static final Pattern PLACE_END = Pattern.compile("(?iu)" + PLACE_BOUNDARY);

    private static final String BENEFICIARY_NAME = "nombre" + GAP + "(?:del" + GAP + "beneficiario|de" + GAP
            + "la" + GAP + "beneficiaria)";
    private static final String CHANGE_NAME = "(?:cambi(?:ar|a|" + E + "|" + O + ")" + GAP + "(?:el" + GAP + ")?"
            + BENEFICIARY_NAME + GAP + "(?:a|por)|" + BENEFICIARY_NAME + GAP + "(?:cambi" + O + GAP
            + "a|debe" + GAP + "(?:decir|ser|quedar" + GAP + "como)))";
    private static final String SPEAKER = "(?:" + INTRO + "|" + CHANGE_NAME + "|" + ROLE + GAP + "(?:se llama|es)"
            + "|mi" + GAP + "(?:hij[ao]|madre|padre|herman[ao]) se llama"
            + "|(?:te|les?|nos)" + GAP + "(?:atiende|escribe|habla|saluda)|me" + GAP + "atendi" + O + ")";
    private static final String SIGN_OFF = "(?:atentamente|atte\\.?|cordialmente|saludos(?: cordiales)?|un saludo|gracias)"
            + SPACE + "(?:[,:]" + GAP + "|[,:]?" + SPACE + "\\R" + SPACE + ")";
    private static final String COURTESY = "(?:sr(?:a|ta)?\\.?|señor(?:a|ita)?)";
    private static final String TITLE = "(?:(?:(?:el|la)" + GAP + ")?(?:" + COURTESY + "|dra?\\.?|don|doña|dña\\.)"
            + GAP + ")?+";
    private static final String OTHER_CUE = "(?:(?:soy|habla|consto como|a nombre de|a la atenci" + O + "n de|firmado por|fdo\\.?"
            + "|(?:habl|contact)" + E + " con|(?<!" + STREET + "(?:de" + GAP + ")?)(?:el|la)" + GAP + COURTESY
            + ")" + AFTER_VERB + "|" + SIGN_OFF + ")";

    private static final String SELF = "yo" + COMMA;
    private static final String NEXT_PLOT = "(?:" + AREA_LABEL + "\\.?(?:" + GAP + STREET_PART + "){1,6}"
            + SEPARATOR + ")?" + BLOCK_LOT;
    // Check every name part. A pasted declaration can follow a label or an earlier name.
    private static final String NEXT_PERSON_FIELD = "(?:ref|referencia|pedido|lote|folio|ticket|caso|c"
            + O + "digo|correo|e-?mail|direcci" + O + "n|domicilio)" + WORD_END + "|" + NEXT_STREET
            + "|" + SPEAKER + AFTER_VERB + "|" + OTHER_CUE + "|" + SELF + "|" + NEXT_PLOT;
    private static final String NOT_PERSON = "(?:pendiente|desconocid[oa]|no|sin|null|por|ver|escrib(?:[ae]|ir)"
            + "|introduzca|introducir|ingres(?:e|ar)|indique|complet(?:e|ar)|rellen(?:e|ar)|un[ao]?"
            + "|(?:el|la)(?!" + GAP + "(?-i:\\p{Lu}))|(?:el|la)" + GAP + "(?:cliente|empresa|usuario|equipo)"
            + "|recursos humanos|departamento|fundaci" + O + "n|asociaci" + O + "n|transferencia"
            + "|cliente|usuario|plan|producto|empresa|equipo|servicio|soporte|atenci" + O + "n"
            + "|(?:mesa|centro) de ayuda|firma (?:digital|electr" + O + "nica|manuscrita)"
            + "|acuse de recibo|aviso de entrega|tarjeta de cr" + E + "dito|factura electr" + O + "nica"
            + "|orden de compra|env" + I + "o gratis)" + WORD_END;
    private static final String INITIALS = "(?:(?!" + NEXT_BIRTH + ")(?-i:\\p{Lu}\\p{M}{0,3}(?:\\."
            + SPACE + "|" + GAP + "))){1,2}+";
    private static final String PERSON_PART = "(?!(?!" + RUT_NAME + ")" + NEXT_LABEL
            + "|" + NEXT_PERSON_FIELD + "|" + NOT_PERSON + ")"
            + PARTICLE + "(?-i:" + NameFields.NAME_PART + ")" + PART_END;
    // A suffix such as "S. A." can instead be two initials before a surname.
    private static final String COMPANY = "(?:s\\.?\\h?[al]|sas|srl|ltda)\\.?+" + WORD_END
            + "(?!" + GAP + "(?-i:\\p{Lu}))";
    private static final String MORE_PART = GAP + "(?!" + COMPANY + ")(?:" + INITIALS + ")?+" + PERSON_PART;
    // Only an explicit "Apellidos, nombres" label lets the name continue across a comma.
    private static final String INVERTED = INVERTED_LABEL + FIELD + "(?<surname>" + PERSON_PART
            + "(?:" + MORE_PART + "){0,3}+)" + COMMA + "(?!" + COMPANY + ")";
    private static final Pattern IDENTIFICATION = Pattern.compile("(?iu)" + COMMA + "me" + GAP + "identifico" + WORD_END);
    private static final Pattern PERSON = Pattern.compile("(?iu)" + START
            + "(?:" + INVERTED + "|" + PERSON_FIELD + FIELD + "|" + SPEAKER + AFTER_VERB
            + "|(?<other>" + OTHER_CUE + "|" + RECEIPT + FIELD + "|(?<self>" + SELF + "))(?!del?" + GAP + "))"
            + TITLE + "(?!" + FILE + ")"
            + "(?<name>(?<initial>" + INITIALS + ")?+" + PERSON_PART
            + "(?<more>" + MORE_PART + "){0,5}+)"
            + "(?!,?" + GAP + COMPANY + ")");

    private static List<Hit> people(String text) {
        var matches = PERSON.matcher(text);
        var names = new ArrayList<Hit>();
        while (matches.find()) {
            if (matches.start("self") >= 0
                    && !IDENTIFICATION.matcher(text).region(matches.end(), text.length()).lookingAt()) {
                // Let an independent cue after "Yo," introduce the name instead.
                matches.region(matches.end("self"), text.length());
                continue;
            }
            // Ambiguous cues such as "soy" can introduce roles or teams. Require a second part or initial.
            if (matches.start("other") >= 0 && matches.start("initial") < 0 && matches.start("more") < 0) {
                continue;
            }
            int surname = matches.start("surname");
            names.add(new Hit("PERSON", surname < 0 ? matches.start("name") : surname, matches.end("name")));
        }
        return names;
    }

    // National numbers need a phone cue. A recognized international prefix supplies its own context.
    private static final String PHONE_SEP = "(?:" + GAP + "|[.-])?";

    // Stop before a separate time or date only once a complete phone number is available.
    // A slash directly after the number can introduce another phone or an availability note.
    private static final String SCHEDULE = GAP + "\\d{1,2}(?::\\d{2}|" + GAP + "a" + GAP + "\\d{1,2}"
            + "|(?:-\\d{1,2})?" + SPACE + "h(?:oras?|rs?)?" + WORD_END
            + "|/(?!" + DIGIT + "(?:" + PHONE_SEP + DIGIT + "){7})(?:\\d|0\\d|1[0-2])" + WORD_END + ")";
    private static final String LOCAL_PHONE = national(8, 11);

    // In "00001 Plaza Mayor Calle Sol 12", only the second street word begins a new address.
    // A street name in its own right can still contain another street word, e.g. Calle La Plaza.
    private static String streetPrefix(boolean insideLocality) {
        String datePrefix = "\\d{1,2}" + GAP + "(?=de" + GAP + ")";
        String nestedStreet = STREET + "(?=\\p{L}|" + NUMBERED_STREET + "|" + datePrefix + ")";
        String stop = (insideLocality ? nestedStreet + "|" : "") + ADDRESS_LABEL + "|" + BLOCK_LOT
                + "|" + MARKER + "(?=" + SPACE + "\\d)";
        String name = "(?!" + NEXT_LABEL + ")(?:" + datePrefix + ")?" + STREET_PART
                + "(?:" + GAP + "(?!" + stop + ")" + STREET_PART + "){0,5}+";
        return STREET + "(?:" + name + "|" + NUMBERED_STREET + ")" + SEPARATOR;
    }

    private static List<Hit> addresses(String text) {
        var street = ADDRESS.matcher(text);
        if (!street.find()) {
            return List.of();
        }
        var hits = new ArrayList<Hit>();
        var tail = PLACE.matcher(text);
        int next;
        do {
            next = street.end();
            // "Carrera Popular 10K" can describe a race. Keep house suffixes like "Calle Sol 10K".
            if (street.start("distance") >= 0 && street.start("marker") < 0
                    && text.regionMatches(true, street.start(), "carrera", 0, 7)) {
                continue;
            }
            int area = componentEnd(tail, NEIGHBORHOOD, next);
            // Without a street, address cue or named area, a block and lot can be inventory.
            if (street.start("plot") == street.start() && area == next) {
                continue;
            }
            int start = street.start("cue") >= 0 ? street.start("plot") : street.start();
            boolean hasPlot = street.start("plot") >= 0 || street.start("parcel") >= 0 || street.start("lot") >= 0;
            // A block and lot can also follow the urbanization after a street.
            if (!hasPlot && area > next) {
                int plot = componentEnd(tail, AREA_PLOT, area);
                hasPlot = plot > area;
                area = plot;
            }
            int district = area > next ? componentEnd(tail, DISTRICT, area) : next;
            // An urbanization after a block and lot can be followed by both district and city.
            if (hasPlot && area > next && district == area) {
                int locality = componentEnd(tail, PLACE, area);
                if (locality > area && componentEnd(tail, PLACE, locality) > locality) {
                    district = locality;
                }
            }
            next = addressEnd(tail, district);
            hits.add(new Hit("ADDRESS", start, next));
        } while (street.find(next));
        return hits;
    }

    // Commit each component once. An invalid suffix must not invalidate an already complete address.
    private static int addressEnd(Matcher tail, int end) {
        int code = componentEnd(tail, POSTCODE, end);
        if (code > end) {
            boolean marked = tail.start("marked") >= 0;
            int city = componentEnd(tail, POSTAL_CITY, code);
            return marked || city > code ? city : end;
        }

        // Without a postcode, require a comma before the locality and a clear boundary after it.
        int city = componentEnd(tail, PLACE, end);
        if (city == end) {
            return end;
        }
        int postal = componentEnd(tail, POSTCODE, city);
        if (postal > city && tail.start("marked") >= 0) {
            return postal;
        }
        return tail.usePattern(PLACE_END).region(city, tail.regionEnd()).lookingAt() ? city : end;
    }

    private static int componentEnd(Matcher tail, Pattern component, int start) {
        return tail.usePattern(component).region(start, tail.regionEnd()).lookingAt() ? tail.end() : start;
    }

    private static String national(int min, int max) {
        var formats = new StringJoiner("|", "(?:", ")");
        formats.add(digitSequence(min, max));
        for (int area = 2; area <= 4; area++) {
            formats.add("\\(" + DIGIT + "{" + area + "}\\)" + PHONE_SEP + digitSequence(min - area, max - area));
        }
        return formats.toString();
    }

    private static String digitSequence(int min, int max) {
        String required = DIGIT + "(?:" + PHONE_SEP + DIGIT + "){" + (min - 1) + "}";
        return min == max ? required : required + "(?:(?!" + SCHEDULE + ")" + PHONE_SEP + DIGIT
                + "){0," + (max - min) + "}";
    }

    private static String international(String prefixes, String number) {
        // Group 1 covers the whole value. Each international alternative captures just
        // its subscriber number, so neither a country code nor a later field counts as a digit.
        String code = "(?:" + prefixes + ")";
        return "(?:(?:\\+|00)" + code + "|\\(\\+" + code + "\\))" + PHONE_SEP + "(" + number + ")";
    }

    private static final String INTERNATIONAL_PHONE = "(?:" + String.join("|",
            international("53|50[2-7]|591|598", national(8, 8)),
            international("34|51|56|593|595", national(9, 9)),
            international("52|57|58", national(10, 10)),
            international("54", "(?:" + national(10, 11) + "|9" + PHONE_SEP + national(10, 10) + ")")) + ")";

    private static Detector number(String type, String cue, String value) {
        return numericMatch(type, "(?:" + cue + ")" + NUMBER_VALUE, value);
    }

    private static Detector numericMatch(String type, String before, String value) {
        return numericMatch(type, before, value, NUMBER_END);
    }

    private static Detector captioned(String type, String value, String caption) {
        return numericMatch(type, CELL_START, value, GAP + caption + CELL_END);
    }

    private static Detector numericMatch(String type, String before, String value, String after) {
        var pattern = Pattern.compile("(?iu)" + START + before + "(" + value + ")" + after);
        return text -> {
            var matcher = pattern.matcher(text);
            if (!matcher.find()) {
                return List.of();
            }
            var hits = new ArrayList<Hit>();
            do {
                var hit = new Hit(type, matcher.start(1), numberEnd(text, matcher));
                if (hasDigit(text, matcher, hit.end())) {
                    hits.add(hit);
                }
            } while (matcher.find());
            return hits;
        };
    }

    // Optional mask characters can also be the closing delimiter of a bold field.
    private static int numberEnd(String text, Matcher match) {
        int end = match.end(1);
        if (text.startsWith("**", match.start() - 2) && !text.startsWith("**", end)) {
            if (text.startsWith("**", end - 1)) {
                return end - 1;
            }
            if (text.startsWith("**", end - 2)) {
                return end - 2;
            }
        }
        return end;
    }

    private static boolean hasDigit(String text, Matcher match, int end) {
        int start = match.start(1);
        for (int group = 2; group <= match.groupCount(); group++) {
            if (match.start(group) >= 0) {
                start = match.start(group);
                break;
            }
        }
        for (int i = start; i < end; i++) {
            if (Character.isDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static final Detector NUMBERS = Detector.combine(
            // A lower-case conjunction ("DNI 00000000 y ...") must stay outside the value.
            number("DOCUMENT", DNI_LABEL, "(?:" + EIGHT + "(?:-?" + LETTER + "| (?-i:[A-Z]))?|" + DIGIT + "{7})"),
            number("DOCUMENT", "n\\.?i\\.?f\\.?", "(?:" + EIGHT + "[- ]?" + LETTER + "|" + NIE + ")"),
            number("DOCUMENT", "n\\.?i\\.?e\\.?", NIE),
            number("DOCUMENT", CEDULA_LABEL, CEDULA_NUMBER),
            number("DOCUMENT", ECUADORIAN_CEDULA, DIGIT + "{10}"),
            number("DOCUMENT", PERUVIAN_DNI, EIGHT),
            number("DOCUMENT", RUC, DIGIT + "{11}(?:" + DIGIT + "{2})?"),
            number("DOCUMENT", RUT, RUT_VALUE),
            number("DOCUMENT", CUIT, DIGIT + "{2}-?" + DIGIT + "{8}-?" + DIGIT),
            number("DOCUMENT", "curp", LETTER + "{4}" + DIGIT + "{6}[hmx*•]" + LETTER + "{5}[a-z0-9*•]" + DIGIT),
            number("DOCUMENT", ELECTOR, ELECTOR_NUMBER),
            number("DOCUMENT", RFC, "(?:" + RFC_LETTER + "|[*•]){3,4}" + DIGIT + "{6}[a-z0-9*•]{3}"),
            number("PASSPORT", PASSPORT_CUE, PASSPORT),
            captioned("DOCUMENT", EIGHT + "-?" + LETTER, DNI + "(?:" + HOLDER + DNI_DETAIL + ")?"),
            // A detached prefix in this order may itself be a label, e.g. "REF 000000 Pasaporte".
            captioned("PASSPORT", "(?!" + LETTER + "{1,3}[-\\h])" + PASSPORT,
                    "pasaporte(?:" + PRESENTED + CAPTION_PLACE + ")?"),
            captioned("PHONE", LOCAL_PHONE, PHONE_CAPTION),
            numericMatch("PHONE", "(?=\\(?\\+)", INTERNATIONAL_PHONE),
            // Without a phone cue, a leading 00 can also belong to a public reference.
            number("PHONE", PHONE_LABEL, "(?:(?=00)" + INTERNATIONAL_PHONE + "|" + LOCAL_PHONE + ")"),
            numericMatch("PHONE", PHONE_LABEL + NUMBER_VALUE + LOCAL_PHONE + SPACE + "/" + SPACE, LOCAL_PHONE));

    private static final String ARROBA = ObfuscationDetector.separator("", "arroba");
    private static final String AT = SPACE + "@" + SPACE;
    private static final String PUNTO = ObfuscationDetector.separator("", "punto");
    private static final String MAIL_DOT = alternatives("\\.", PUNTO);
    private static final String MAILBOX = "(?=[_.+%-]{0,63}+[\\p{L}0-9])" + EmailPatterns.LOCAL + "{1,64}+";
    private static final String DOMAIN = "[\\p{L}0-9][\\p{L}\\p{M}0-9-]{0,62}+(?<!-)";
    // Spoken punctuation also occurs in prose. Exclude empty fields and weights ("arroba de"),
    // and require a known ending so "punto final" and file extensions cannot finish an address.
    private static final String MAIL_LABEL = "(?:correo|electr" + O + "nico|e-?mail|es)";
    private static final String MAIL_SUFFIX = "(?:com|org|net|edu|gov|gob|info|io|me|eu|us|es|ar|bo|br|cl|co|cr|cu|do"
            + "|ec|gt|hn|mx|ni|pa|pe|pr|py|sv|uy|ve)";
    private static final Pattern DICTATED_EMAIL = Pattern.compile("(?iu)"
            + EmailPatterns.START + "((?!" + MAIL_LABEL + ARROBA + "|a" + PUNTO + "de" + WORD_END + ")"
            // Require a spoken separator before a complete literal mailbox could end.
            + MAILBOX + "(?=" + alternatives(PUNTO, ARROBA, AT + DOMAIN + PUNTO) + ")"
            + "(?:" + PUNTO + MAILBOX + "){0,5}+" + alternatives(ARROBA, AT)
            + "(?!de" + PUNTO + ")" + DOMAIN + "(?:" + MAIL_DOT + DOMAIN + "){0,4}"
            // A suffix like "me" can begin another mailbox, including "me . sol [at] ...".
            + MAIL_DOT + MAIL_SUFFIX + ")" + END
            + "(?!" + ObfuscationDetector.LOCAL_CONTINUATION + ObfuscationDetector.AT + ")");

    private static List<Hit> dictatedEmails(String text) {
        var candidate = DICTATED_EMAIL.matcher(text);
        if (!candidate.find()) {
            return List.of();
        }
        // In "a@foo.org punto b@bar.org", foo.org belongs to the first mailbox.
        // Walk both matchers in order and retry after that domain, preserving b's own span.
        var addresses = ObfuscationDetector.EMAIL.matcher(text);
        boolean more = addresses.find();
        var hits = new ArrayList<Hit>();
        do {
            while (more && addresses.end() <= candidate.start(1)) {
                more = addresses.find();
            }
            if (more && addresses.start("domain") <= candidate.start(1)) {
                candidate.region(addresses.end(), text.length());
            } else {
                hits.add(new Hit("EMAIL", candidate.start(1), candidate.end()));
            }
        } while (candidate.find());
        return hits;
    }

    // Scan mailboxes once and walk both sorted lists. Defer only if the entire number is inside
    // a mailbox. The last group alone can look like an email when a phone has spaces.
    private static final Detector EMAILS = new RegexDetector("EMAIL", EmailPatterns.PLAIN, 1);

    private static List<Hit> numbers(String text, List<Hit> dictated) {
        var numbers = NUMBERS.detect(text);
        if (!numbers.isEmpty() && !dictated.isEmpty()) {
            // Keep separately labeled documents and passports so overlapping types stay SENSITIVE.
            numbers = DetectionText.additional(dictated, numbers, (email, number) -> number.type().equals("PHONE"));
        }
        return numbers.isEmpty() || text.indexOf('@') < 0 ? numbers
                : DetectionText.additional(EMAILS.detect(text), numbers, (email, number) -> true);
    }

    private static final Pattern RUT_AS_NAME = Pattern.compile("(?iu)" + START + RUT_NAME + "\\z");

    // Only an actual person match can claim the ambiguous RUT cue. Check adjacent
    // pairs in reading order, with at most the four horizontal spaces allowed by GAP.
    private static List<Hit> peopleAndContacts(String text) {
        var names = people(text);
        var dictated = dictatedEmails(text);
        var numbers = numbers(text, dictated);
        if (dictated.isEmpty() && (names.isEmpty() || numbers.isEmpty())) {
            return names.isEmpty() ? numbers : names;
        }
        int cursor = 0;
        int count = names.size();
        for (var number : numbers) {
            while (cursor < count && names.get(cursor).end() < number.start() - 4) {
                cursor++;
            }
            if (cursor < count && names.get(cursor).end() < number.start() && number.type().equals("DOCUMENT")
                    && RUT_AS_NAME.matcher(text).region(names.get(cursor).start(), number.end()).find()) {
                continue;
            }
            names.add(number);
        }
        names.addAll(dictated);
        return names;
    }

    private static final Detector RULES = Detector.combine(
            SpanishDetector::peopleAndContacts,
            OcrMailbox::spanish,
            match("DATE_OF_BIRTH", BIRTH_LABEL + BIRTH_DATE + FIELD_END),
            match("DATE_OF_BIRTH", CELL_START + BIRTH_DATE + GAP + BIRTH_NOUN + CELL_END),
            SpanishDetector::addresses);

    private static Detector match(String type, String expression) {
        return new RegexDetector(type, Pattern.compile("(?iu)" + START + expression), 1);
    }

    @Override
    public List<Hit> detect(String text) {
        return DetectionText.detect(text, RULES);
    }
}

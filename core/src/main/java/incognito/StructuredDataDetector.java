package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class StructuredDataDetector implements Detector {

    private static final String SPACE = "\\h{0,4}+";
    private static final String BREAK = "\\h{1,4}+";
    private static final String FIELD_SEPARATOR = "[\\h:=,#\"'>]";
    private static final String CONNECTOR = "(?:\\h{1,4}+(?:de|da|do|dela|dele|el|foi|consta|como|teste|test|is|was|as|"
            + "number|code|says|should be|número|é|em|para|deveria ser|deve ser|on|to)){0,4}"
            + FIELD_SEPARATOR + "{1,8}+";
    private static final String PT_NUMBER_MARK = "(?:n\\.?[º°]" + FIELD_SEPARATOR + "{0,8}+)?";
    // Longer field entries require a specific Brazilian document format. Never skip arbitrary words.
    private static final String PT_DOCUMENT_ENTRY = "[\"'”’]?,?" + BREAK
            + "(?:digitei|informei|preenchi|escrevi|(?:(?:e )?agora |tem )?(?:o )?n[uú]mero(?: de registro)?(?: é)?)"
            + "[\\h:=]{1,8}+[\"'“‘]?";
    private static final String CEP_CUE = "\\b(?:cep|zipcode|código postal|codigo postal)(?: de (?:casa|entrega|residência))?"
            + "[\\h:?=,\"'>]{1,8}+";
    private static final Pattern CEP_PREFIX = Pattern.compile("(?iu)(?:" + CEP_CUE + "|" + OcrFieldDetector.POSTAL_CUE + ")\\z");
    private static final String IBAN = "[a-z]{2}\\d{2}(?:[a-z0-9]{11,30}|"
            + BREAK + "[a-z0-9]{4}" + BREAK + "[a-z0-9]{4}" + BREAK
            + "(?:(?:[a-z0-9]{4}" + BREAK + "){1,5}\\d{1,4}|\\d{3,4}))";
    private static final String CNPJ = "\\d{2}\\.?" + SPACE + "\\d{3}\\.?" + SPACE + "\\d{3}"
            + SPACE + "/?" + SPACE + "\\d{4}" + SPACE + "-?" + SPACE + "\\d{2}";
    // The first twelve positions can contain letters. Require the standard punctuation or a CNPJ label.
    private static final String FORMATTED_CNPJ = "[a-z0-9]{2}\\." + SPACE + "[a-z0-9]{3}\\." + SPACE
            + "[a-z0-9]{3}" + SPACE + "/" + SPACE + "[a-z0-9]{4}" + SPACE + "-" + SPACE + "\\d{2}";
    private static final String CPF = "\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}";
    private static final String CARD = "\\d{4}(?:[.\\h-]?\\d{4}){3}";
    private static final Pattern ACCOUNT = Pattern.compile("(?i)(?<![a-z0-9])(?<iban>" + IBAN
            + ")(?![a-z0-9])|(?<!\\d)(?<card>" + CARD + ")(?!\\d)|(?<!\\d)" + CNPJ + "(?!\\d)"
            + "|(?<![\\p{L}\\d])" + FORMATTED_CNPJ + "(?![\\p{L}\\d])");
    private static final String ID = "(?:[a-z]{1,10}+(?:-[a-z]{1,10}+)?-?[a-z]?)?\\d{4,20}+[a-z]?";
    private static final String SPLIT_ID = "[a-z](?:" + BREAK + "[a-z]){0,7}(?:" + SPACE + "-" + SPACE
            + "[a-z](?:" + BREAK + "[a-z]){0,7}){0,2}" + SPACE + "-" + SPACE + "\\d(?:" + SPACE + "\\d){3,17}+";
    private static final String REFERENCE = "(?-i:[A-Z]{1,10})(?:-|\\h{1,3})\\d{2,10}(?:-\\d{2,8}){0,3}";
    private static final String FILE = "(?:claim|reference|receipt|request|note|section|file|order|booking|invoice|"
            + "ticket|case|incident|insurance card|policy|record|form|reservation|shipment|pledge|contract|lease|voucher|"
            + "shipping label|chart|ordem(?: de servi[çc]o)?|guia(?: de autoriza[çc][ãa]o)?|código|documento|"
            + "protocolo|matrícula|inscrição|pedido|registro|reserva|contrato|vale[- ]presente)";
    private static final String FILE_QUALIFIER = "(?:\\h{1,4}for(?:\\h{1,4}(?-i:\\p{Lu})[\\p{L}'’-]{1,30}){1,4}"
            + "|(?:\\h{1,4}\\p{L}{1,30}+){0,5}(?:\\h{1,4}(?:pra|para|pela|passa a ser|issued)"
            + "|\\.?\\h{1,4}é(?:\\h{1,4}[ao])?)|\\h{1,4}cancelad[oa]|,\\h{1,4}(?:[ao]|número))?";
    private static final String PHONE_CUE = "\\b(?:phone|telephone|telefone|celular|fone|call(?: back)?|callback|"
            + "mobile|tel|whatsapp|dial|ligue|liga|n[uú]mero de contato|contact number)"
            + "(?:\\h{1,4}(?:fixo|no formato|at|me at)|,\\h{1,4}digite)?" + CONNECTOR;
    private static final String PHONE_SEP = SPACE + "[-.]?" + SPACE;

    // Prefer a complete ten-digit phone before a time or count.
    private static final String LOCAL_NUMBER = digits(4) + PHONE_SEP + digits(4);
    private static final String BR_SUBSCRIBER = "(?:" + LOCAL_NUMBER + "(?=" + OcrPhone.NEXT_VALUE + ")|(?:\\d" + SPACE
            + ")?" + LOCAL_NUMBER + ")";

    private static final Detector POSTAL = new PostalAddressDetector();
    private static final Detector FIELDS = Detector.combine(
            new OcrFieldDetector(),
            match("PHONE", PHONE_CUE + "(\\d{10,11}|" + digits(10) + "(?:(?!" + OcrPhone.NEXT_VALUE + ")"
                    + SPACE + "\\d)?|\\d{3,5}-\\d{4}|" + CPF + ")(?!\\d)"));
    private static final Pattern LOCAL_AND_HOUSE = Pattern.compile("(" + OcrPhone.SPACED_LOCAL + ")" + BREAK + "(?=\\d)");
    private static final Pattern HOUSE_AFTER_PHONE = Pattern.compile(BREAK + "(?=\\d)");

    // Alphanumeric CNPJs and IBANs can contain just two digits. Keep them with
    // short references, separate from the rules requiring at least eight digits.
    private static final Detector REFERENCES = DetectionText.requiringDigits(2,
            match("CNPJ", "\\bcnpj(?: d[ao] (?:cliente|titular|empresa|fornecedor))?" + CONNECTOR + PT_NUMBER_MARK
                    + "([a-z0-9]{12}\\d{2})(?![\\p{L}\\d])"),
            text -> ACCOUNT.matcher(text).results().map(hit -> {
                var type = hit.start("iban") >= 0 ? "IBAN" : hit.start("card") >= 0 ? "CREDIT_CARD" : "CNPJ";
                return new Hit(type, hit.start(), hit.end());
            }).toList(),
            match("PASSPORT", "\\b(?:passaporte(?: novo)?|passport|travel document|documento de viagem)"
                    + "(?:[,\\h]{1,4}(?:\\p{L}{1,18}\\h{1,4}){0,5}(?:como|as)[\\h:=]{1,4}|" + CONNECTOR + ")"
                    + "(?:n(?:[º°]|o\\.?)" + SPACE + ")?(" + ID + "|" + SPLIT_ID + "|[a-z]{1,3}"
                    + BREAK + "\\d(?:" + SPACE + "\\d){4,9})\\b"),
            match("PASSPORT", "\\bpassaporte" + PT_DOCUMENT_ENTRY + "([a-z]{2}\\d{6})\\b"),
            match("DRIVER_LICENSE", "\\b(?:(?:driving|driver(?:['’]s)?) )?licen[sc]e" + CONNECTOR
                    + "([a-z]{1,4}-\\d(?:-\\d{2,6}){1,3}|" + REFERENCE + "|" + ID + ")\\b"),
            match("DOCUMENT", "\\b" + FILE + FILE_QUALIFIER + CONNECTOR
                    + "(?!(?:HTTP\\h{1,3}[1-5]\\d{2}|ISO\\h{1,3}\\d{4,5})\\b(?!-\\d))(" + REFERENCE + ")\\b"),
            match("DOCUMENT", "\\b(?:documento?|state id|account|conta|código|identificaç[ãa]o|identity number)"
                    + CONNECTOR + "(" + ID + "|" + SPLIT_ID + ")\\b"));

    private static final Detector LONG_NUMBERS = DetectionText.requiringDigits(8,
            match("CEP", CEP_CUE + "(" + digits(8) + ")(?!\\d)"),
            match("DOCUMENT", "\\b(?:cns|cart[aã]o (?:do sus|sus|nacional de sa[uú]de))"
                    + CONNECTOR + "(" + digits(15) + ")(?!\\d)"),
            match("SSN", "(?<!\\d)(\\d{3}" + SPACE + "[/-]" + SPACE + "\\d{2}" + SPACE + "[/-]" + SPACE + "\\d{4})(?!\\d)"),
            match("SSN", "\\b(?:ssn|social security number)" + CONNECTOR + "(\\d{9})(?!\\d)"),
            match("CPF", "(?<!\\d)(" + CPF + ")(?!\\d)"),
            match("CPF", "\\bcpf(?: d[ao] (?:cliente|titular))?" + CONNECTOR + "(\\d(?:[.\\h-]{0,4}\\d){10})(?!\\d)"),
            match("DRIVER_LICENSE", "\\bcnh(?:,?\\h{1,4}(?:que é|escrevi)|\\.\\h{1,4}é)?" + CONNECTOR
                    + PT_NUMBER_MARK + "(" + digits(11) + ")(?!\\d)"),
            match("DRIVER_LICENSE", "\\bcnh" + PT_DOCUMENT_ENTRY + "(\\d{11})\\b"),
            match("RG", "(?<!\\d)(\\d{8}-[0-9X]|\\d{2}[.\\h]\\d{3}[.\\h]\\d{3}[\\h-][0-9X])(?!\\d)"),
            match("CREDIT_CARD_EXPIRY", "(?<!\\d)" + CARD + "[,;\\h]{1,6}(?:expir(?:es|ation)|validade|expiry)"
                    + "(?: date)?" + CONNECTOR + "(\\d{1,2}[/.-](?:\\d{1,2}[/.-])?\\d{2,4})(?!\\d)"),
            match("PHONE", "(?<![\\p{L}\\d])((?:55[.\\h-])?\\d{2}[.\\h-]\\d{4,5}[.\\h-]\\d{4})(?!\\d)"),
            match("PHONE", "(?<!\\d)((?:1" + BREAK + ")?" + area(3) + BREAK + digits(3)
                    + BREAK + digits(4) + ")(?!\\d)"),
            match("PHONE", "(?<!\\d)(\\+" + SPACE + "(?:1" + PHONE_SEP + area(3) + PHONE_SEP + digits(3)
                    + PHONE_SEP + digits(4) + "|5" + SPACE + "5" + PHONE_SEP + area(2) + PHONE_SEP
                    + BR_SUBSCRIBER + "))(?!\\d)"),
            match("PHONE", "(?<!\\d)((?:1[.\\h-])?" + area(3) + PHONE_SEP + digits(3) + SPACE + "[-.]" + SPACE + digits(4) + ")(?!\\d)"),
            match("PHONE", "(?<!\\d)(\\(" + SPACE + digits(2) + SPACE + "\\)" + PHONE_SEP
                    + BR_SUBSCRIBER + ")(?!\\d)"));

    private static final Detector RULES = Detector.combine(
            StructuredDataDetector::contactFields,
            new IpAddressDetector(),
            new BirthDateDetector(),
            REFERENCES, LONG_NUMBERS);

    // In "Phone: 555 O123 123 Main Street" the phone rule can take the house number.
    // Conversely a short house number may pull the last phone group into the address.
    // Resolve only actual overlaps before combining types and assigning restoration rights.
    private static List<Hit> contactFields(String text) {
        var addresses = POSTAL.detect(text);
        var fields = FIELDS.detect(text);
        if (addresses.isEmpty() || fields.isEmpty()) {
            return addresses.isEmpty() ? fields : addresses;
        }
        var result = new ArrayList<>(addresses);
        int cursor = 0;
        for (var field : fields) {
            while (cursor < addresses.size() && addresses.get(cursor).start() <= field.start()) {
                cursor++;
            }
            if (!field.type().equals("PHONE") || cursor == addresses.size()) {
                result.add(field);
                continue;
            }
            var address = addresses.get(cursor);
            if (!address.type().equals("ADDRESS") || address.start() >= field.end() || address.end() <= field.end()) {
                result.add(field);
                continue;
            }
            // Prefer the complete number if a distinct house number still follows.
            var gap = HOUSE_AFTER_PHONE.matcher(text).region(field.end(), address.end());
            if (gap.lookingAt() && PostalAddressDetector.isStreet(text, gap.end(), address.end())) {
                result.set(cursor, new Hit("ADDRESS", gap.end(), address.end()));
            }
            else {
                var local = LOCAL_AND_HOUSE.matcher(text).region(field.start(), address.end());
                if (local.lookingAt() && local.end() >= address.start()
                        && PostalAddressDetector.isStreet(text, local.end(), address.end())) {
                    result.set(cursor, new Hit("ADDRESS", local.end(), address.end()));
                    field = new Hit("PHONE", field.start(), local.end(1));
                }
            }
            result.add(field);
        }
        return result;
    }

    static boolean hasPostalCue(String text, int start) {
        return CEP_PREFIX.matcher(text).region(Math.max(0, start - 48), start).useTransparentBounds(true).find();
    }

    private static String digits(int count) {
        return "\\d(?:" + SPACE + "\\d){" + (count - 1) + "}";
    }

    private static String area(int count) {
        return "(?:\\(" + SPACE + digits(count) + SPACE + "\\)|" + digits(count) + ")";
    }

    private static Detector match(String type, String expression) {
        var pattern = Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return new RegexDetector(type, pattern, 1);
    }

    @Override
    public List<Hit> detect(String text) {
        return DetectionText.detect(text, RULES);
    }
}

package incognito;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public enum DetectionProfile {
    STRICT, BALANCED, PERFORMANCE;

    // DetectionProfile and EnglishDetector independently predict these numbers.
    // A contact or personal identifier cue anywhere in the message vetoes the exception.
    private static final Pattern PERSONAL_ID = Pattern.compile(
            "(?iu)s[\\W_]*+s[\\W_]*+n|social|soc[\\W_]*+sec|tax"
                    + "|(?<![a-z])(?:(?:i?t|e)[\\W_]*+i[\\W_]*+n|s[\\W_]*+s(?:[\\W_]*+a)?|tel|sms)(?![a-z])");
    private static final String EQUIPMENT = "(?:warehouse|equipment|machinery|machine|forklift|conveyor|"
            + "pallet|pump|compressor|generator|motor|valve|filter|belt|gasket|carton|tool|spare part)";
    // An unqualified ID elsewhere in the message can refer back to the inventory value.
    private static final String ID_QUALIFIER = "(?:serial|part|equipment|asset|warehouse)";
    private static final Pattern PRIVATE_CUE = Pattern.compile(
            "(?iu)phone|call|mobile|cell|fax|text|dial|reach|contact|landline|hotline|whatsapp|voicemail"
                    + "|support|direct|line|\\bring\\b|help|message|extension|emergency|customer|client|employee|patient"
                    + "|personal|passport|account|license|birth|identity|password|telefone|tel[eé]fono|fone|celular"
                    + "|contato|m[oó]vil|ligue|liga|ll[aá]m|marque|mensaj|mensag|l[ií]nea|ramal|atendimento"
                    + "|\\b(?:for|to|para|de|of)\\h{1,4}(?:(?:this|the|that|este|esse|el|o)\\h{1,4})?" + EQUIPMENT + "\\b"
                    + "|['’]s\\s++(?:number|digits|id)\\b"
                    + "|(?<![a-z])i[\\W_]*+d(?![a-z])(?<!\\b" + ID_QUALIFIER + "\\h{1,4}id)"
                    + "|student|applicant|resident|citizen|subscriber|personnel|contractor|tenant|\\bdependent"
                    + "|worker|staff|badge|beneficiar|security|\\bnational|identif|pension"
                    + "|bank|card|credit|debit|financ|pay|routing|wallet|loan|iban|swift|insur|deposit|salary"
                    + "|conta|cuenta|banc|tarjeta|cart[aã]o|medical|private|member|owner|address|licence|credential"
                    + "|\\b(?:my|mine|your|his|her|their|meu|minha|mi|pin|dob|cpf|rg|dni|vin)\\b");
    // Only an explicit field or instruction qualifies. Never exclude a 3-3-4 phone.
    private static final String GROUPED_CODE = "\\d{3}-\\d{2}-\\d{4}";
    private static final String CODE_END = "(?=\\)?[.,;:?!]?(?:\\s|\\z))";
    private static final String PRODUCT_LABEL = "(?:sku|(?:stock|part|catalog(?:ue)?|inventory|product)"
            + "\\h{1,4}(?:no\\.?|number|code|label|item)|(?:shelf|bin)\\h{1,4}(?:label|code)"
            + "|warehouse\\h{1,4}(?:bin|lot))";
    // Keep the inventory grammar in sync across the rules and the model. Only the model
    // can return fragments and additional code formats. A generic tag needs an adjacent object.
    private static final String PHYSICAL_OBJECT = "(?:" + EQUIPMENT
            + "|truck|cart|cabinet|shelf|rack|crate|box|fan|gun|drill|saw|press|scale|wrench|scanner|printer|laptop"
            + "|unit|component|device|assembly|appliance|panel|fixture|module|frame)";
    private static final String MARKED_OBJECT = PHYSICAL_OBJECT
            + "\\h{1,4}(?:marked|labell?ed|stamped|engraved|s/n"
            + "|(?:with|bearing)\\h{1,4}(?:(?:a|the)\\h{1,4})?"
            + "(?:(?:red|yellow|green|blue|black|white|orange|metal|plastic)\\h{1,4})?"
            + "(?:tag|label|stamp|stencil|plate))";
    // Require a physical object even when a short location phrase separates it from the serial.
    private static final String ATTACHED_LABEL = "(?:" + PHYSICAL_OBJECT
            + "\\h{1,4}(?:(?:in|on|at|by|behind|under)\\h{1,4}(?:the\\h{1,4})?[a-z]{2,20}\\h{1,4})?"
            + "(?:bears|bearing)\\h{1,4}(?:the\\h{1,4})?serial\\h{1,4}(?:number|no\\.?)"
            + "|asset tag\\h{1,4}on\\h{1,4}(?:the\\h{1,4})?(?:[a-z]{2,16}\\h{1,4})?"
            + PHYSICAL_OBJECT + "\\h{1,4}(?:reads|says|shows))";
    // Require a physical object or explicit inventory wording. Bare serials remain protected.
    private static final String EQUIPMENT_LABEL = "\\b(?:(?:equipment|warehouse)\\h{1,4}id"
            + "|(?:with|under|by|bearing)\\h{1,4}(?:the\\h{1,4})?(?:asset tag|inventory code|sku|barcode)"
            + "|catalog(?:ue)?\\h{1,4}(?:number|item|code|no\\.?)"
            + "|(?:boxes|cartons|cases|pallets|crates|units)\\h{1,4}of\\h{1,4}product"
            + "|(?:listed|indexed|catalogu?ed|stocked)\\h{1,4}under\\h{1,4}(?:part|" + PRODUCT_LABEL + ")"
            + "|" + ATTACHED_LABEL + "|" + MARKED_OBJECT + "|" + EQUIPMENT
            + "(?:['’]s)?[\\h,:]{1,4}(?:" + PRODUCT_LABEL + "|asset tag|" + ID_QUALIFIER
            + "\\h{1,4}(?:no\\.?|number|id|code)))[\\h:#]{1,6}(?:is\\h{1,4})?";
    // A bare asset field needs a maintenance status on its right.
    private static final String ASSET_FIELD = "asset[\\h:#]{1,6}(?=" + GROUPED_CODE + "[,;]\\h{1,4}"
            + "(?:(?:awaiting|pending)\\h{1,4}(?:repair|inspection|calibration|maintenance)"
            + "|in service|out of service|repaired|inspected)\\b)";
    private static final Pattern PRODUCT_CODE = Pattern.compile(
            "(?i)(?:" + EQUIPMENT_LABEL + "|(?:\\A|[,;|\\t\\r\\n])\\h{0,4}(?:" + ASSET_FIELD
                    + "|" + PRODUCT_LABEL + "[\\h:#]{1,6}(?=" + GROUPED_CODE
                    + "(?:[;,]?\\h{1,4}(?:sold|priced|in stock)\\b|\\h{1,4}[-–—|]\\h{1,4}\\p{L}|[.]?\\h{0,4}\\z|[.]\\h))"
                    + "|part[\\h:#]{1,6}(?=" + GROUPED_CODE
                    + "\\h{1,4}\\|\\h{0,4}(?:qty\\.?|quantity)[\\h:=]{1,6}\\d{1,6}\\b)"
                    + "|use\\h{1,4}part\\h{1,4}(?=\\d{3}-\\d{2}-\\d{4}\\h{1,4}for\\b)"
                    + "|part\\h{1,4}(?=\\d{3}-\\d{2}-\\d{4}\\h{1,4}(?:supersedes|replaces|fits)\\b))"
                    + ")(" + GROUPED_CODE + ")" + CODE_END);

    private static final Set<String> NUMBER_TYPES = Set.of("PHONE", "CPF", "CNPJ", "RG", "SSN", "CEP",
            "DOCUMENT", "DRIVER_LICENSE", "PASSPORT", "CREDIT_CARD", "IBAN");

    private static final Detector FALLBACK = Detector.combine(
            Detector.baseline(), new ObfuscationDetector(), new SpokenNumberDetector());

    private static final Detector FORMATTED_NUMBERS = DetectionText.requiringDigits(8,
            rule("PHONE", "(?<![0-9])(?:\\+55[ .-]?)?(?:\\([0-9]{2}\\)|[0-9]{2})[ .-]?9?[0-9]{4}[- .][0-9]{4}(?![0-9])"),
            rule("PHONE", "(?<![0-9])\\+55[0-9]{10,11}(?![0-9])"),
            rule("RG", "(?<![0-9])[0-9]{8}[Xx](?![0-9])"),
            labeled("DATE_OF_BIRTH", "nascimento|nascido|nascida|data_nasc|birthdate", "\\d{4}-\\d{2}-\\d{2}|\\d{2}/\\d{2}/\\d{4}"),
            labeled("CEP", "cep|zipcode", "\\d{5}-?\\d{3}"));

    private static final Detector STRUCTURED = Detector.combine(new StructuredDataDetector(), FORMATTED_NUMBERS);

    private static final Detector BROAD_NUMBERS = DetectionText.requiringDigits(4,
            rule("DOCUMENT", "(?<!\\d)\\d{6,20}(?!\\d)"),
            rule("DATE", "(?<!\\d)\\d{4}-\\d{2}-\\d{2}(?!\\d)"),
            rule("DATE", "(?<!\\d)\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4}(?!\\d)"),
            rule("PHONE", "(?<!\\d)(?:\\+55[ .-]?)?\\(?\\d{2}\\)?[ .-]9?\\d{4}[- .]?\\d{4}(?!\\d)"));

    public Detector detector(Detector local) {
        Detector model = this == PERFORMANCE ? text -> List.of() :
                Detector.combine(Objects.requireNonNull(local, "Local detector required"));
        return text -> {
            var raw = FALLBACK.detect(text);
            var parsed = STRUCTURED.detect(text);
            var codes = productCodes(text, parsed);
            var fallback = codes.isEmpty() ? raw : raw.stream().filter(hit -> !codes.contains(hit)).toList();
            var fields = OcrPhone.separateMailboxes(text,
                    codes.isEmpty() ? parsed : parsed.stream().filter(hit -> !codes.contains(hit)).toList(), fallback);
            // A numeric or date-shaped mailbox must retain its original EMAIL authorization.
            var structured = fields.isEmpty() || fallback.isEmpty() ? fields
                    : DetectionText.additional(fallback, fields, (hit, candidate) ->
                            hit.type().equals("EMAIL") && (NUMBER_TYPES.contains(candidate.type())
                                    || candidate.type().equals("DATE_OF_BIRTH")));
            var rules = DetectionText.additional(structured, fallback, DetectionProfile::preferNumber);
            var predictions = DetectionText.additional(structured, model.detect(text), (hit, prediction) ->
                    preferNumber(hit, prediction) || isPostalFragment(text, hit, prediction));
            var hits = Detector.combine(ignored -> structured, ignored -> rules, ignored -> predictions).detect(text);
            if (this != STRICT) {
                return hits;
            }
            var names = NameFields.broad(text, hits);
            var candidates = names.isEmpty() ? BROAD_NUMBERS.detect(text)
                    : Detector.combine(ignored -> names, BROAD_NUMBERS).detect(text);
            var broad = DetectionText.additional(hits, candidates, (hit, candidate) -> true);
            return broad.isEmpty() ? hits : Detector.combine(ignored -> hits, ignored -> broad).detect(text);
        };
    }

    private static Set<Detector.Hit> productCodes(String text, List<Detector.Hit> fields) {
        if (fields.stream().noneMatch(hit -> hit.type().equals("SSN"))) {
            return Set.of();
        }
        var codes = PRODUCT_CODE.matcher(text);
        if (!codes.find() || PERSONAL_ID.matcher(text).find() || PRIVATE_CUE.matcher(text).find()) {
            return Set.of();
        }
        var matches = new HashSet<Detector.Hit>();
        do {
            matches.add(new Detector.Hit("SSN", codes.start(1), codes.end(1)));
        } while (codes.find());
        return matches;
    }

    private static boolean preferNumber(Detector.Hit structured, Detector.Hit candidate) {
        return NUMBER_TYPES.contains(structured.type())
                && (NUMBER_TYPES.contains(candidate.type()) || candidate.type().equals("SENSITIVE"));
    }

    // Called only for contained predictions. A model can classify part of a labeled CEP as an address.
    private static boolean isPostalFragment(String text, Detector.Hit hit, Detector.Hit prediction) {
        return hit.type().equals("CEP") && prediction.type().equals("ADDRESS")
                && (prediction.start() > hit.start() || prediction.end() < hit.end())
                && StructuredDataDetector.hasPostalCue(text, hit.start());
    }

    private static Detector labeled(String type, String names, String value) {
        var pattern = Pattern.compile("(?iu)\\b(?:" + names + ")\\b[\\s\"':=/]{1,10}(?:em\\s+)?(" + value + ")(?!\\d)");
        return new RegexDetector(type, pattern, 1);
    }

    private static Detector rule(String type, String expression) {
        return Detector.pattern(type, Pattern.compile(expression));
    }
}

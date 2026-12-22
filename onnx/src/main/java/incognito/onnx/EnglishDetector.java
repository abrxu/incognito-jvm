package incognito.onnx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class EnglishDetector extends WordPieceDetector {

    private static final List<String> TYPES = List.of(
            "PERSON", "EMAIL", "PHONE", "SSN", "CREDIT_CARD", "IP_ADDRESS", "PASSPORT", "DRIVER_LICENSE",
            "API_KEY", "IBAN", "ADDRESS", "DOCUMENT", "DATE_OF_BIRTH", "USERNAME", "PASSWORD");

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
    private static final String GROUPED_CODE = "(?:\\d{2}-\\d{7}|\\d{2,3}-\\d{2}-\\d{4})";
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
    private static final Pattern EQUIPMENT_NUMBER = Pattern.compile(
            "(?i)" + EQUIPMENT_LABEL + "(\\d{6,9})" + CODE_END);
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

    // Address predictions can stop at different words in the name of the issuing organization.
    private static final Pattern ORGANIZATION_NOTICE = Pattern.compile(
            "((?:[A-Z][a-z]{1,24}\\h{1,4}){2,4}(?:District|Supply|Utilities|Transit|Authority))"
                    + "\\h{1,4}(?:reports|announces|has\\h{1,4}(?:discontinued|recalled|announced)"
                    + "|(?:Adult|Student|Youth)\\h{1,4}(?:day|weekly|monthly)\\h{1,4}pass)\\b");
    private static final Pattern BATCH_CODE = Pattern.compile(
            "(?i)\\b(?:routing|shipping|sorting|tracking)\\h{1,4}code[^.\\r\\n]{0,32}\\.\\h{1,4}"
                    + "(?:this\\h{1,4})?batch\\h{1,4}reads[\\h:]{1,4}(\\d{6,12})(?=[.]?\\h{0,4}\\z)");
    private static final Pattern METER_READING = Pattern.compile(
            "(?i)\\bmeter\\h{1,4}reading(?:\\h{1,4}at\\h{1,4}(?:installation|removal|start|end))?"
                    + "[\\h:=]{1,6}(\\d{5,12})\\h{1,4}(?:kWh|MWh|Wh)\\b");

    private static final Pattern AUDIO_CONNECTOR_LABEL = Pattern.compile(
            "(?i:\\b(?:option|setting|button|menu item)\\h{1,4}labell?ed\\h{1,4}(?:headphone|audio|microphone))"
                    + "\\h{1,4}(Jack)\\b(?!['’\\p{Pd}])", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern ADDRESS_CUE = Pattern.compile(
            "(?i)\\b(?:address|street|road|houses?|apartments?|apts?|unit|units(?=\\h+\\d)|suites?|floors?|flats?|zip|postcode"
                    + "|(?:lives?\\h+at|(?:deliver|mail)\\h+to|(?:room|dorm|office|building|delivery\\h+location)"
                    + "(?:\\h+(?:number|code))?(?:\\h+is)?)[\\h:]+http)\\b");
    private static final Pattern HTTP_STATUS = Pattern.compile(
            "\\b(HTTP)\\h+([1-5]\\d{2})(?=[.!?](?:\\s|$)|$)");
    private static final List<Pattern> COUNTS_AND_STATUS = List.of(
            Pattern.compile("(?i)\\bqueue\\h+(?:shows|has|contains)\\h+(\\d{1,3})\\h+(?-i:jobs?)(?=\\h+and\\b|[.!?]?$)"),
            Pattern.compile("(?i)\\b(?:http(?: status)?|(?:failed with|returned|received) status)"
                    + "(?: code)?(?: is|[:=])?\\h+([1-5]\\d{2})(?=\\h+(?:after|before|during|while)\\b|[.!?](?:\\s|$)|$)"),
            Pattern.compile("(?i)\\b(?:and|have|has|are|with)\\h+(\\d{1,3})\\h+(?-i:pending|remaining|available|left)[.!?]?$"),
            Pattern.compile("(?i)\\b(?:serves?|feeds?|(?:recipe|ingredients?|servings?)\\b[^\\r\\n]{0,120}\\bfor)"
                    + "\\h+(\\d{1,3})\\h+(?-i:people|guests|portions|servings|muffins|cookies|cupcakes|pancakes)[.!?]?$"));

    // A title-cased first name between a personal role and a reported action.
    // Require a lowercase role to exclude compound titles. A generic -ed suffix
    // also accepts bare infinitives after modals ("Will need", "May proceed").
    private static final Pattern PERSONAL_ROLE = Pattern.compile(
            "(?i:\\b(?:my|our|your|his|her|their))\\h{1,4}(?:friend|neighbor|neighbour|"
                    + "daughter|son|sister|brother|wife|husband|mother|father|aunt|uncle|cousin|"
                    + "mom|mum|dad|stepdad|stepmom|grandma|grandpa|partner|"
                    + "manager|coworker|colleague|supervisor|boss|intern|assistant|receptionist|"
                    + "nurse|patient|doctor|pharmacist|dietitian|therapist|dentist|vet|teacher|coach|"
                    + "mechanic|plumber|electrician|builder|technician|driver|barber|landlord|"
                    + "lawyer|accountant|tutor|cashier|waiter|chef|carpenter|gardener)"
                    + "\\h{1,4}(?!(?:Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday|Today|Tomorrow|Yesterday)\\b)"
                    + "(\\p{Lu}\\p{Ll}{1,30})\\h{1,4}"
                    + "(?:approved|asked|called|charged|checked|confirmed|emailed|explained|fixed|helped|"
                    + "offered|ordered|picked|replied|reported|requested|signed|started|texted|turned|visited|"
                    + "wrote|said|sent|left|chose|told|found|made|took|brought|gave|"
                    + "went|saw|met|spoke|bought|drove|came|did|was|had|"
                    + "(?:[Ii]|you|we|they|he|she)['’](?:re|m|ll|ve|s|d))\\b", Pattern.UNICODE_CHARACTER_CLASS);

    public EnglishDetector(Path directory) {
        this(directory, 1);
    }

    public EnglishDetector(Path directory, int maxConcurrentInferences) {
        this(directory, new InferenceLimits(maxConcurrentInferences));
    }

    public EnglishDetector(Path directory, InferenceLimits limits) {
        this(directory, limits, InferenceObserver.NOOP);
    }

    public EnglishDetector(Path directory, InferenceLimits limits, InferenceObserver observer) {
        super(directory, "model_quantized.onnx",
                "eeaa9875b23b04b4c54ef759d03db9d1ba1554838f8fb26c5d96fa551df93d02",
                "d4b83e05c192ef949fb84889afbbf9b321d0ca580e9b82f509c913867f3755ac",
                TYPES, false, limits, observer);
    }

    @Override
    List<Hit> filter(String text, List<Hit> hits) {
        boolean ignored = isCountOrStatus(text, hits) || isAudioConnectorLabel(text, hits);
        if (!ignored && !hits.isEmpty() && !PERSONAL_ID.matcher(text).find()) {
            boolean allowProducts = !PRIVATE_CUE.matcher(text).find();
            hits = hits.stream().filter(hit -> !isPublicValue(text, hit, allowProducts)).toList();
        }
        return addRoleNames(text, ignored ? List.of() : hits);
    }

    private static boolean isPublicValue(String text, Hit hit, boolean allowProducts) {
        if (allowProducts && hit.type().equals("DOCUMENT") && matchesField(EQUIPMENT_NUMBER, text, hit, false)) {
            return true;
        }
        if (allowProducts && (hit.type().equals("SSN") || hit.type().equals("DOCUMENT") || hit.type().equals("PHONE"))
                && matchesField(PRODUCT_CODE, text, hit, true)) {
            return true;
        }
        if (hit.type().equals("ADDRESS") && hit.start() == 0 && !ADDRESS_CUE.matcher(text).find()) {
            var notice = ORGANIZATION_NOTICE.matcher(text);
            return notice.lookingAt() && hit.end() <= notice.end(1) && Character.isWhitespace(text.charAt(hit.end()));
        }
        if (hit.type().equals("DOCUMENT") && matchesField(BATCH_CODE, text, hit, false)) {
            return true;
        }
        return (hit.type().equals("DOCUMENT") || hit.type().equals("PHONE")) && matchesField(METER_READING, text, hit, false);
    }

    // The model can split a product code at hyphens. Keep every prediction crossing a field boundary.
    private static boolean matchesField(Pattern pattern, String text, Hit hit, boolean allowFragments) {
        var field = pattern.matcher(text).region(Math.max(0, hit.start() - 96), Math.min(text.length(), hit.end() + 64))
                .useTransparentBounds(true).useAnchoringBounds(false);
        while (field.find() && field.start(1) <= hit.start()) {
            if (allowFragments ? hit.end() <= field.end(1)
                    : field.start(1) == hit.start() && field.end(1) == hit.end()) {
                return true;
            }
        }
        return false;
    }

    static boolean isAudioConnectorLabel(String text, List<Hit> hits) {
        if (hits.size() != 1 || !hits.getFirst().type().equals("PERSON")) {
            return false;
        }
        var hit = hits.getFirst();
        var label = AUDIO_CONNECTOR_LABEL.matcher(text);
        while (label.find() && label.start(1) <= hit.start()) {
            if (label.start(1) == hit.start() && label.end(1) == hit.end()) {
                return true;
            }
        }
        return false;
    }

    // Preserve existing predictions, including longer names. Both inputs are in reading order.
    static List<Hit> addRoleNames(String text, List<Hit> hits) {
        var match = PERSONAL_ROLE.matcher(text);
        if (!match.find()) {
            return hits;
        }
        var expanded = new ArrayList<Hit>(hits.size() + 1);
        int cursor = 0;
        do {
            int start = match.start(1);
            int end = match.end(1);
            while (cursor < hits.size() && hits.get(cursor).end() <= start) {
                expanded.add(hits.get(cursor++));
            }
            if (cursor == hits.size() || hits.get(cursor).start() >= end) {
                expanded.add(new Hit("PERSON", start, end));
            }
        } while (match.find());
        expanded.addAll(hits.subList(cursor, hits.size()));
        return List.copyOf(expanded);
    }

    static boolean isCountOrStatus(String text, List<Hit> hits) {
        if (hits.size() == 1) {
            return isCountOrStatus(text, hits.getFirst());
        }
        if (hits.size() != 2 || ADDRESS_CUE.matcher(text).find()) {
            return false;
        }
        var status = HTTP_STATUS.matcher(text);
        return status.find(hits.getFirst().start())
                && hits.getFirst().equals(new Hit("ADDRESS", status.start(1), status.end(1)))
                && hits.getLast().equals(new Hit("ADDRESS", status.start(2), status.end(2)));
    }

    static boolean isCountOrStatus(String text, Hit hit) {
        if (!hit.type().equals("ADDRESS") || ADDRESS_CUE.matcher(text).find()) {
            return false;
        }
        // The English model can label the entire HTTP status or just its digits.
        if (hit.end() - hit.start() > 3) {
            var status = HTTP_STATUS.matcher(text);
            return status.find(hit.start()) && status.start() == hit.start() && status.end() == hit.end();
        }
        for (var pattern : COUNTS_AND_STATUS) {
            var match = pattern.matcher(text);
            while (match.find() && match.start(1) <= hit.start()) {
                if (match.start(1) == hit.start() && match.end(1) == hit.end()) {
                    return true;
                }
            }
        }
        return false;
    }

    static List<Hit> decode(List<CasedWordPiece.Piece> pieces, float[][] logits) {
        return decode(pieces, logits, TYPES);
    }
}

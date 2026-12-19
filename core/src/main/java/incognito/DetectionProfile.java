package incognito;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public enum DetectionProfile {
    STRICT, BALANCED, PERFORMANCE;

    private static final Set<String> NUMBER_TYPES = Set.of("PHONE", "CPF", "CNPJ", "RG", "SSN", "CEP",
            "DOCUMENT", "DRIVER_LICENSE", "PASSPORT", "CREDIT_CARD", "IBAN");

    private static final Detector FALLBACK = Detector.combine(
            Detector.baseline(), new ObfuscationDetector(), new SpokenNumberDetector());

    private static final Detector STRUCTURED = Detector.combine(
            new StructuredDataDetector(),
            rule("PHONE", "(?<![0-9])(?:\\+55[ .-]?)?(?:\\([0-9]{2}\\)|[0-9]{2})[ .-]?9?[0-9]{4}[- .][0-9]{4}(?![0-9])"),
            rule("PHONE", "(?<![0-9])\\+55[0-9]{10,11}(?![0-9])"),
            rule("RG", "(?<![0-9])[0-9]{8}[Xx](?![0-9])"),
            labeled("DATE_OF_BIRTH", "nascimento|nascido|nascida|data_nasc|birthdate", "\\d{4}-\\d{2}-\\d{2}|\\d{2}/\\d{2}/\\d{4}"),
            labeled("CEP", "cep|zipcode", "\\d{5}-?\\d{3}"));

    private static final String NAME_WORD = "(?=\\p{Lu})(?!" + ObfuscationDetector.FIELD_LABEL + ")\\p{Lu}[\\p{Ll}\\p{M}]{1,48}";

    private static final Detector BROAD = Detector.combine(
            rule("PERSON", "(?<![\\p{L}\\p{M}])(?!(?:Text|Call|Email|Contact|Put|For|Leave)(?:\\h{1,4}" + NAME_WORD + "){2}(?![\\p{L}\\p{M}]))"
                    + NAME_WORD + "(?:[ \\t]+(?:(?:d[aeo]s?|e)[ \\t]+)?" + NAME_WORD + "){1,6}(?![\\p{L}\\p{M}])"),
            rule("DOCUMENT", "(?<!\\d)\\d{6,20}(?!\\d)"),
            rule("DATE", "(?<!\\d)\\d{4}-\\d{2}-\\d{2}(?!\\d)"),
            rule("DATE", "(?<!\\d)\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4}(?!\\d)"),
            rule("PHONE", "(?<!\\d)(?:\\+55[ .-]?)?\\(?\\d{2}\\)?[ .-]9?\\d{4}[- .]?\\d{4}(?!\\d)"));

    public Detector detector(Detector local) {
        Detector model = this == PERFORMANCE ? text -> List.of() :
                Detector.combine(Objects.requireNonNull(local, "Local detector required"));
        return text -> {
            var structured = STRUCTURED.detect(text);
            var rules = DetectionText.additional(structured, FALLBACK.detect(text), DetectionProfile::preferNumber);
            var predictions = DetectionText.additional(structured, model.detect(text), (hit, prediction) ->
                    preferNumber(hit, prediction) || isPostalFragment(text, hit, prediction));
            var hits = Detector.combine(ignored -> structured, ignored -> rules, ignored -> predictions).detect(text);
            if (this != STRICT) {
                return hits;
            }
            var broad = DetectionText.additional(hits, BROAD.detect(text), (hit, candidate) -> true);
            return broad.isEmpty() ? hits : Detector.combine(ignored -> hits, ignored -> broad).detect(text);
        };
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

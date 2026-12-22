package incognito;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@FunctionalInterface
public interface Detector {
    record Hit(String type, int start, int end) {
        private static final Pattern LABEL = Pattern.compile("[A-Z][A-Z0-9_]{0,47}");

        void validate(String text) {
            if (type == null || !LABEL.matcher(type).matches() || !DetectionText.validSpan(text, start, end)) {
                throw new IllegalArgumentException("Invalid detection");
            }
        }
    }

    /**
     * Return nonempty spans in the original text using Java UTF-16 indices,
     * start inclusive and end exclusive. Neither endpoint may split a surrogate
     * pair, even if another hit covers the entire pair.
     */
    List<Hit> detect(String text);

    static Detector pattern(String type, Pattern pattern) {
        return new RegexDetector(type, pattern, 0);
    }

    /**
     * Compiles a trusted, configured rule. Diagnostics identify its configuration key
     * without including the expression or its syntax error details.
     */
    static Detector configuredPattern(String type, String expression, String key) {
        if (type == null || !Hit.LABEL.matcher(type).matches()) {
            throw new IllegalArgumentException(key + ".type must match " + Hit.LABEL.pattern());
        }
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException(key + ".pattern must be nonblank");
        }
        try {
            var compiled = Pattern.compile(expression);
            if (compiled.matcher("").find()) {
                throw new IllegalArgumentException(key + ".pattern must not match empty input");
            }
            return pattern(type, compiled);
        }
        catch (PatternSyntaxException failure) {
            throw new IllegalArgumentException(key + ".pattern must be a valid Java regular expression");
        }
    }

    static Detector combine(Detector... sources) {
        var detectors = List.of(sources);
        if (detectors.isEmpty()) {
            throw new IllegalArgumentException("At least one detector is required");
        }
        return text -> {
            var ordered = new ArrayList<Hit>();
            for (var detector : detectors) {
                var hits = detector.detect(text);
                if (!hits.isEmpty()) {
                    ordered.addAll(hits);
                }
            }
            if (ordered.isEmpty()) {
                return List.of();
            }
            ordered.sort(Comparator.comparingInt(Hit::start));
            var merged = new ArrayList<Hit>(ordered.size());
            for (var hit : ordered) {
                hit.validate(text);
                if (merged.isEmpty() || hit.start() >= merged.getLast().end()) {
                    merged.add(hit);
                }
                else {
                    var previous = merged.removeLast();
                    var type = previous.type().equals(hit.type()) ? hit.type() : "SENSITIVE";
                    merged.add(new Hit(type, previous.start(), Math.max(previous.end(), hit.end())));
                }
            }
            return List.copyOf(merged);
        };
    }

    /**
     * Additional Spanish field and contact rules. Combine with an existing detector
     * to retain its coverage, including email addresses.
     */
    static Detector spanish() {
        return SpanishDetector.INSTANCE;
    }

    static Detector baseline() {
        var email = new RegexDetector("EMAIL", EmailPatterns.PLAIN, 1);
        var cpf = pattern("CPF", Pattern.compile("(?<![0-9])[0-9]{3}[.]?[0-9]{3}[.]?[0-9]{3}-?[0-9]{2}(?![0-9])"));
        return combine(email, cpf);
    }
}

package incognito;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class IdentityState {

    private static final Pattern PUNCTUATION = Pattern.compile("[\\p{P}\\s]+");
    private static final Pattern NUMERIC_PART = Pattern.compile("[\\p{Nd}./-]+");
    private static final Pattern NAME_SEPARATOR = Pattern.compile("[\\p{M}\\p{Cf}\\h._*·-]+");
    private static final Pattern FIRST_WORD = Pattern.compile("(?U)\\S+");
    private static final Pattern LEADING_NAME = Pattern.compile("^[\\p{L}\\p{M}]{3,48}(?=\\h+\\p{L})");
    private static final int MAX_DOCUMENT_LENGTH = 64;

    private record Value(String type, String text) {
        @Override
        public String toString() {
            return "Value[type=" + type + "]";
        }
    }

    final Scope scope;
    private final Map<String, String> people = new HashMap<>();
    private final Map<Value, Map<String, String>> peopleByName = new HashMap<>();
    private final Map<Value, String> values = new HashMap<>();
    private final Set<Value> observations = new HashSet<>();
    private final Map<Value, List<Range>> documents = new HashMap<>();

    IdentityState() {
        this(new Scope());
    }

    private IdentityState(Scope scope) {
        this.scope = scope;
    }

    IdentityState copy() {
        var copy = new IdentityState(scope.copy());
        copy.people.putAll(people);
        peopleByName.forEach((name, refs) -> copy.peopleByName.put(name, new HashMap<>(refs)));
        copy.values.putAll(values);
        copy.observations.addAll(observations);
        copy.documents.putAll(documents);
        return copy;
    }

    String personToken(String id) {
        String token = people.get(id);
        if (token == null) {
            throw new IllegalArgumentException("Unknown application ID");
        }
        return token;
    }

    String protect(String text, List<Detector.Hit> detected, List<IdentityBinding> bindings, int limit) {
        for (var hit : detected) {
            hit.validate(text);
        }
        for (var binding : bindings) {
            if (!DetectionText.validSpan(text, binding.start(), binding.end())) {
                throw new IllegalArgumentException("Invalid UTF-16 span");
            }
        }
        var anchors = new LinkedHashMap<Detector.Hit, String>();
        for (var binding : bindings) {
            if (binding.type().equals("PERSON")) {
                var hit = hit(binding);
                var name = value(text, hit);
                var token = person(name, binding.applicationId());
                if (!anchors.getOrDefault(hit, token).equals(token)) {
                    throw new IllegalArgumentException("One occurrence cannot identify two people");
                }
                anchors.put(hit, token);
                checkLimit(limit);
            }
        }
        var removed = new HashSet<Scope.Edge>();
        for (var binding : bindings) {
            if (binding.previousToken() != null) {
                var owner = personToken(binding.applicationId());
                scope.unlink(owner, binding.relation(), binding.previousToken());
                removed.add(new Scope.Edge(owner, binding.relation(), binding.previousToken()));
            }
        }
        for (var binding : bindings) {
            if (!binding.type().equals("PERSON")) {
                var hit = hit(binding);
                String owner = personToken(binding.applicationId());
                String token = issue(value(text, hit));
                if (removed.contains(new Scope.Edge(owner, binding.relation(), token))) {
                    throw new IllegalArgumentException("Conflicting attribute correction");
                }
                scope.link(owner, binding.relation(), token);
                anchors.put(hit, token);
                checkLimit(limit);
            }
        }
        var shorts = shortNames();
        var candidates = candidateSpellings(shorts);
        var hits = merge(text, detected, shorts.keySet(), anchors.keySet(), limit);
        var spans = new ArrayList<Scope.Span>();
        anchors.forEach((hit, token) -> spans.add(new Scope.Span(hit.start(), hit.end(), token)));
        for (var hit : hits) {
            if (!covered(hit, anchors.keySet())) {
                String token = reference(value(text, hit), shorts, candidates);
                spans.add(new Scope.Span(hit.start(), hit.end(), token));
                checkLimit(limit);
            }
        }
        return spans.isEmpty() ? null : scope.protect(text, spans);
    }

    private record Range(int start, int end) {}

    void checkReplay(List<String> window) {
        if (window.isEmpty()) {
            return;
        }
        var known = vocabulary(shortNames().keySet());
        known.addAll(documents.keySet());
        if (known.isEmpty()) {
            return;
        }
        var check = new ReplayCheck(known);
        for (var protectedText : window) {
            var scanner = new TokenScanner(protectedText);
            int cursor = 0;
            while (scanner.find()) {
                check.segment(protectedText, cursor, scanner.start());
                cursor = scanner.end();
            }
            check.segment(protectedText, cursor, protectedText.length());
        }
    }

    /** Local to this replay window. Never retain a summary across turns. */
    private static final class ReplayCheck {
        private final Value[] values;
        private int shortest = Integer.MAX_VALUE;
        private long[] required;

        ReplayCheck(Set<Value> known) {
            values = known.toArray(Value[]::new);
            for (var value : values) {
                shortest = Math.min(shortest, value.text().length());
            }
        }

        void segment(String text, int start, int end) {
            if (end - start < shortest) {
                return;
            }
            // For a few references, direct searches are cheaper than scanning the segment twice.
            long missing = 0;
            if (values.length >= 8) {
                if (required == null) {
                    required = new long[values.length];
                    for (int i = 0; i < values.length; i++) {
                        var needle = values[i].text();
                        required[i] = characters(needle, 0, Math.min(needle.length(), Long.SIZE));
                    }
                }
                missing = ~characters(text, start, end);
            }
            // Search only literal text. Adjacent token delimiters '<' and '>' are
            // neither word characters nor numeric separators for the boundary checks.
            for (int i = 0; i < values.length; i++) {
                if (required != null && (required[i] & missing) != 0) {
                    continue;
                }
                if (nextMatch(text, values[i], start, end) >= 0) {
                    throw new IllegalStateException("History contains an unprotected reference");
                }
            }
        }

        // Every UTF-16 unit in an exact match must also occur in the segment.
        // Collisions can only trigger extra exact checks, never suppress a match.
        private static long characters(String text, int start, int end) {
            long present = 0;
            for (int i = start; i < end; i++) {
                present |= 1L << (text.charAt(i) & 63);
            }
            return present;
        }
    }

    private Set<Value> vocabulary(Set<Value> firstNames) {
        var known = new HashSet<>(observations);
        known.addAll(values.keySet());
        var punctuation = PUNCTUATION.matcher("");
        known.removeIf(value -> punctuation.reset(value.text()).matches());
        known.addAll(peopleByName.keySet());
        known.addAll(firstNames);
        var seen = new HashSet<Value>();
        for (var name : values.keySet()) {
            if (!name.type().equals("PERSON")) {
                continue;
            }
            var word = LEADING_NAME.matcher(name.text());
            if (word.find()) {
                var first = new Value("PERSON", word.group());
                if (!seen.add(first)) {
                    known.add(first);
                }
            }
        }
        return known;
    }

    private List<Detector.Hit> merge(String text, List<Detector.Hit> detections, Set<Value> firstNames,
            Set<Detector.Hit> anchors, int limit) {
        var classified = new HashMap<Range, String>();
        var evidence = new ArrayList<>(anchors);
        var trusted = new HashSet<Range>();
        anchors.forEach(anchor -> trusted.add(new Range(anchor.start(), anchor.end())));
        for (var hit : detections) {
            var observation = value(text, hit);
            if (observation.text().isBlank()) {
                throw new IllegalArgumentException("Invalid detection");
            }
            if (!trusted.contains(new Range(hit.start(), hit.end()))) {
                observations.add(observation);
                if (!covered(hit, anchors)) {
                    evidence.add(hit);
                }
            }
            if (observations.size() > limit) {
                throw new IllegalStateException("Conversation observation limit reached");
            }
            classify(classified, hit);
        }
        rememberDocuments(text, evidence, limit);
        var inferred = new HashMap<Range, String>();
        documents.forEach((document, parts) -> {
            for (int start = nextMatch(text, document, 0); start >= 0; start = nextMatch(text, document, start + 1)) {
                for (var part : parts) {
                    classify(inferred, new Detector.Hit(document.type(), start + part.start(), start + part.end()));
                }
            }
        });
        for (var value : vocabulary(firstNames)) {
            for (int index = nextMatch(text, value, 0); index >= 0; index = nextMatch(text, value, index + 1)) {
                classify(inferred, new Detector.Hit(value.type(), index, index + value.text().length()));
            }
        }
        inferred.forEach(classified::putIfAbsent);
        String isolated = text.strip();
        if (isolated.codePoints().allMatch(Character::isDigit)
                && values.containsKey(new Value("PHONE", isolated)) && values.containsKey(new Value("CPF", isolated))) {
            int start = text.indexOf(isolated);
            var range = new Range(start, start + isolated.length());
            classified.replace(range, "PHONE", "SENSITIVE");
            classified.replace(range, "CPF", "SENSITIVE");
        }
        var ordered = classified.entrySet().stream()
                .map(entry -> new Detector.Hit(entry.getValue(), entry.getKey().start(), entry.getKey().end()))
                .sorted(Comparator.comparingInt(Detector.Hit::start)
                        .thenComparing(Comparator.comparingInt(Detector.Hit::end).reversed()))
                .toList();
        var merged = new ArrayList<Detector.Hit>();
        for (var hit : ordered) {
            if (merged.isEmpty() || hit.start() >= merged.getLast().end()) {
                merged.add(hit);
            }
            else if (hit.end() > merged.getLast().end()) {
                var previous = merged.removeLast();
                merged.add(new Detector.Hit("SENSITIVE", previous.start(), hit.end()));
            }
        }
        return merged;
    }

    private void rememberDocuments(String text, List<Detector.Hit> detections, int limit) {
        if (detections.size() < 2) {
            return;
        }
        var hits = detections.stream().sorted(Comparator.comparingInt(Detector.Hit::start)).toList();
        for (int i = 0; i < hits.size(); i++) {
            var first = hits.get(i);
            if (first.type().equals("PERSON") || !numericPart(text, first)) {
                continue;
            }
            int start = first.start();
            int end = first.end();
            var parts = new ArrayList<Range>();
            parts.add(new Range(0, end - start));
            while (i + 1 < hits.size()) {
                var next = hits.get(i + 1);
                if (!next.type().equals(first.type()) || next.start() < end || next.start() > end + 1
                        || (next.start() > end && "./-".indexOf(text.charAt(end)) < 0)
                        || next.end() - start > MAX_DOCUMENT_LENGTH || !numericPart(text, next)) {
                    break;
                }
                end = next.end();
                parts.add(new Range(next.start() - start, end - start));
                i++;
            }
            if (parts.size() > 1 && Character.isDigit(text.codePointAt(start))
                    && Character.isDigit(text.codePointBefore(end))) {
                documents.putIfAbsent(new Value(first.type(), text.substring(start, end)), List.copyOf(parts));
                if (documents.size() > limit) {
                    throw new IllegalStateException("Conversation document limit reached");
                }
            }
        }
    }

    private static boolean numericPart(String text, Detector.Hit hit) {
        return NUMERIC_PART.matcher(text).region(hit.start(), hit.end()).matches();
    }

    private static void classify(Map<Range, String> types, Detector.Hit hit) {
        types.merge(new Range(hit.start(), hit.end()), hit.type(),
                (first, second) -> first.equals(second) ? first : "SENSITIVE");
    }

    private String person(Value name, String applicationId) {
        var byId = peopleByName.computeIfAbsent(name, ignored -> new HashMap<>());
        return byId.computeIfAbsent(applicationId, id -> {
            var token = scope.issue("PERSON", name.text());
            var canonical = people.putIfAbsent(id, token);
            if (canonical == null) {
                scope.registerApplicationId(token, id);
            }
            else {
                scope.link(token, "ALIAS_OF", canonical);
            }
            return token;
        });
    }

    private String issue(Value value) {
        return values.computeIfAbsent(value, key -> scope.issue(key.type(), key.text()));
    }

    private Map<Value, Set<String>> shortNames() {
        if (peopleByName.isEmpty()) {
            return Map.of();
        }
        var candidates = new HashMap<Value, Set<String>>();
        peopleByName.forEach((name, refs) -> {
            var word = FIRST_WORD.matcher(name.text());
            if (!word.find()) {
                return;
            }
            var first = new Value("PERSON", word.group());
            var tokens = candidates.computeIfAbsent(first, ignored -> new HashSet<>());
            refs.keySet().forEach(id -> tokens.add(personToken(id)));
        });
        return candidates;
    }

    private static String spelling(String name) {
        var decomposed = Normalizer.normalize(name, Normalizer.Form.NFKD);
        return NAME_SEPARATOR.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private Map<String, Set<String>> candidateSpellings(Map<Value, Set<String>> firstNames) {
        if (peopleByName.isEmpty()) {
            return Map.of();
        }
        var result = new HashMap<String, Set<String>>();
        firstNames.forEach((name, tokens) -> result.computeIfAbsent(spelling(name.text()), ignored -> new HashSet<>())
                .addAll(tokens));
        peopleByName.forEach((name, people) -> {
            var candidates = result.computeIfAbsent(spelling(name.text()), ignored -> new HashSet<>());
            people.keySet().forEach(id -> candidates.add(personToken(id)));
        });
        return result;
    }

    private String reference(Value value, Map<Value, Set<String>> shorts, Map<String, Set<String>> variants) {
        if (value.type().equals("PERSON") && !peopleByName.isEmpty()) {
            var refs = peopleByName.getOrDefault(value, Map.of());
            var candidates = new HashSet<>(shorts.getOrDefault(value, Set.of()));
            refs.keySet().forEach(id -> candidates.add(personToken(id)));
            String variant = spelling(value.text());
            if (variant.codePointCount(0, variant.length()) >= 3) {
                candidates.addAll(variants.getOrDefault(variant, Set.of()));
            }
            if (candidates.size() > 1) {
                return scope.pending("PERSON", value.text(), candidates);
            }
        }
        return issue(value);
    }

    private static int nextMatch(String text, Value value, int start) {
        return nextMatch(text, value, start, text.length());
    }

    private static int nextMatch(String text, Value value, int start, int limit) {
        var needle = value.text();
        if (needle.length() > limit - start) {
            return -1;
        }
        boolean person = value.type().equals("PERSON");
        boolean shortValue = needle.length() <= 4 && needle.codePointCount(0, needle.length()) <= 2;
        for (int index = text.indexOf(needle, start, limit); index >= 0; index = text.indexOf(needle, index + 1, limit)) {
            int end = index + needle.length();
            if (person || shortValue) {
                if ((index > 0 && Character.isLetterOrDigit(text.codePointBefore(index)))
                        || (end < text.length() && Character.isLetterOrDigit(text.codePointAt(end)))) {
                    continue;
                }
                if (!person && numericNeighbor(text, index, end)) {
                    continue;
                }
            }
            return index;
        }
        return -1;
    }

    private static boolean numericNeighbor(String text, int start, int end) {
        String separators = "./-:,";
        return (start > 1 && Character.isDigit(text.codePointAt(start)) && separators.indexOf(text.charAt(start - 1)) >= 0
                && Character.isDigit(text.codePointBefore(start - 1)))
                || (end + 1 < text.length() && Character.isDigit(text.codePointBefore(end))
                && separators.indexOf(text.charAt(end)) >= 0
                && Character.isDigit(text.codePointAt(end + 1)));
    }

    private static boolean covered(Detector.Hit hit, Set<Detector.Hit> anchors) {
        for (var anchor : anchors) {
            if (hit.start() >= anchor.start() && hit.end() <= anchor.end()) {
                return true;
            }
            if (hit.start() < anchor.end() && anchor.start() < hit.end()) {
                throw new IllegalArgumentException("Detection crosses a trusted binding");
            }
        }
        return false;
    }

    private static Detector.Hit hit(IdentityBinding binding) {
        return new Detector.Hit(binding.type(), binding.start(), binding.end());
    }

    private static Value value(String text, Detector.Hit hit) {
        if (!DetectionText.validSpan(text, hit.start(), hit.end())) {
            throw new IllegalArgumentException("Invalid UTF-16 span");
        }
        return new Value(hit.type(), text.substring(hit.start(), hit.end()));
    }

    private void checkLimit(int maxReferences) {
        if (scope.referenceCount() > maxReferences) {
            throw new IllegalStateException("Conversation reference limit reached");
        }
    }
}

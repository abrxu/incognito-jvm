package incognito;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

@FunctionalInterface
public interface Detector {
    record Hit(String type, int start, int end) {}

    List<Hit> detect(String text);

    static Detector pattern(String type, Pattern pattern) {
        return text -> pattern.matcher(text).results()
                .map(match -> new Hit(type, match.start(), match.end())).toList();
    }

    static Detector combine(Detector... sources) {
        var detectors = List.of(sources);
        if (detectors.isEmpty()) {
            throw new IllegalArgumentException("At least one detector is required");
        }
        return text -> {
            var ordered = detectors.stream().flatMap(detector -> detector.detect(text).stream())
                    .sorted(Comparator.comparingInt(Hit::start)).toList();
            var merged = new ArrayList<Hit>();
            for (var hit : ordered) {
                if (hit.start() < 0 || hit.end() <= hit.start() || hit.end() > text.length()
                        || !hit.type().matches("[A-Z][A-Z0-9_]{0,47}")) {
                    throw new IllegalArgumentException("Invalid detection");
                }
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

    static Detector baseline() {
        String local = "[\\p{L}\\p{M}0-9._%+-]";
        var email = pattern("EMAIL", Pattern.compile("(?<!" + local + ")" + local
                + "++@[\\p{L}\\p{M}0-9.-]+[.][\\p{L}\\p{M}]{2,}"));
        var cpf = pattern("CPF", Pattern.compile("(?<![0-9])[0-9]{3}[.]?[0-9]{3}[.]?[0-9]{3}-?[0-9]{2}(?![0-9])"));
        return combine(email, cpf);
    }
}

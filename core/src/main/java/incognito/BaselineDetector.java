package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class BaselineDetector implements Detector {
    private static final Detector CPF = Detector.pattern("CPF", Pattern.compile(
            "(?<![0-9])[0-9]{3}[.]?[0-9]{3}[.]?[0-9]{3}-?[0-9]{2}(?![0-9])"));
    private static final Detector BOTH = Detector.combine(BaselineDetector::emails, CPF);
    static final Detector INSTANCE = new BaselineDetector();

    private BaselineDetector() {}

    @Override
    public List<Hit> detect(String text) {
        if (!DetectionText.hasAsciiDigits(text, 11)) {
            return emails(text);
        }
        return text.indexOf('@') < 0 ? CPF.detect(text) : BOTH.detect(text);
    }

    static List<Hit> emails(String text) {
        int at = text.indexOf('@');
        if (at < 0) {
            return List.of();
        }
        // A plain local part cannot cross a space. Keep the full input for lookbehind
        // and UTF-16 offsets, and stop once the remaining suffix has no '@'.
        var matcher = EmailPatterns.PLAIN.matcher(text);
        if (!matcher.find(text.lastIndexOf(' ', at) + 1)) {
            return List.of();
        }
        var first = new Hit("EMAIL", matcher.start(1), matcher.end(1));
        if (text.indexOf('@', matcher.end()) < 0 || !matcher.find()) {
            return List.of(first);
        }
        var hits = new ArrayList<Hit>();
        hits.add(first);
        do {
            hits.add(new Hit("EMAIL", matcher.start(1), matcher.end(1)));
        } while (text.indexOf('@', matcher.end()) >= 0 && matcher.find());
        return List.copyOf(hits);
    }
}

package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class RegexDetector implements Detector {
    private final String type;
    private final Pattern pattern;
    private final int group;

    RegexDetector(String type, Pattern pattern, int group) {
        this.type = type;
        this.pattern = pattern;
        this.group = group;
    }

    @Override
    public List<Hit> detect(String text) {
        var matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return List.of();
        }
        var first = new Hit(type, matcher.start(group), matcher.end(group));
        if (!matcher.find()) {
            return List.of(first);
        }
        var hits = new ArrayList<Hit>(2);
        hits.add(first);
        do {
            hits.add(new Hit(type, matcher.start(group), matcher.end(group)));
        } while (matcher.find());
        return List.copyOf(hits);
    }
}

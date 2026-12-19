package incognito;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

public final class Evaluate {
    private static final Pattern MARK = Pattern.compile("\\[([A-Z][A-Z0-9_]*):([^\\]]+)]");

    public static void main(String[] args) throws Exception {
        var detector = Detector.baseline();
        var counts = new TreeMap<String, int[]>();
        try (var lines = Files.lines(Path.of(args[0].isBlank() ? "samples.txt" : args[0]))) {
            for (var line : (Iterable<String>) lines::iterator) {
                var matcher = MARK.matcher(line);
                var plain = new StringBuilder();
                var expected = new HashSet<Detector.Hit>();
                int cursor = 0;
                while (matcher.find()) {
                    plain.append(line, cursor, matcher.start());
                    int start = plain.length();
                    plain.append(matcher.group(2));
                    expected.add(new Detector.Hit(matcher.group(1), start, plain.length()));
                    cursor = matcher.end();
                }
                plain.append(line, cursor, line.length());
                if (plain.indexOf("[") >= 0 || plain.indexOf("]") >= 0)
                    throw new IllegalArgumentException("Invalid markup");
                for (var hit : detector.detect(plain.toString()))
                    counts.computeIfAbsent(hit.type(), key -> new int[3])[expected.remove(hit) ? 0 : 1]++;
                for (var hit : expected)
                    counts.computeIfAbsent(hit.type(), key -> new int[3])[2]++;
            }
        }
        counts.forEach((type, c) -> System.out.printf(Locale.ROOT,
                "%s TP=%d FP=%d FN=%d precision=%s recall=%s%n", type, c[0], c[1], c[2],
                ratio(c[0], c[0] + c[1]), ratio(c[0], c[0] + c[2])));
    }

    static String ratio(int matched, int total) {
        return total == 0 ? "n/a" : String.format(Locale.ROOT, "%.3f", (double) matched / total);
    }
}

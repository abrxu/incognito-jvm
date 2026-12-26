package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import incognito.Detector.Hit;

record DetectionText(String text, int[] positions, int[] ends) {
    // Use only for rule families with an unconditional minimum on this exact view.
    // Fullwidth and other decimal digits are mapped before scanning normalized rules.
    static Detector requiringDigits(int minimum, Detector... sources) {
        var rules = Detector.combine(sources);
        return text -> hasAsciiDigits(text, minimum) ? rules.detect(text) : List.of();
    }

    static boolean hasAsciiDigits(String text, int minimum) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9' && ++count == minimum) {
                return true;
            }
        }
        return false;
    }

    static boolean validSpan(String text, int start, int end) {
        return start >= 0 && end > start && end <= text.length()
                && !splitsPair(text, start) && !splitsPair(text, end);
    }

    private static boolean splitsPair(String text, int index) {
        return index > 0 && index < text.length() && Character.isSurrogatePair(text.charAt(index - 1), text.charAt(index));
    }

    static DetectionText of(String raw) {
        return normalize(raw, false);
    }

    static List<Hit> detect(String raw, Detector detector) {
        var compact = of(raw);
        var primary = compact.detect(detector);
        if (compact.text.length() == raw.length() || raw.codePoints().noneMatch(DetectionText::invisible)) {
            return primary;
        }
        var separated = normalize(raw, true).detect(detector);
        var additional = additional(primary, separated, (hit, candidate) -> true);
        return additional.isEmpty() ? primary : Detector.combine(ignored -> primary, ignored -> additional).detect(raw);
    }

    static List<Hit> additional(List<Hit> primary, List<Hit> secondary, BiPredicate<Hit, Hit> preferPrimary) {
        if (primary.isEmpty() || secondary.isEmpty()) {
            return secondary;
        }
        var additional = new ArrayList<Hit>();
        int cursor = 0;
        for (var hit : secondary) {
            while (cursor < primary.size() && primary.get(cursor).end() <= hit.start()) {
                cursor++;
            }
            if (cursor == primary.size() || primary.get(cursor).start() > hit.start() || primary.get(cursor).end() < hit.end()
                    || !preferPrimary.test(primary.get(cursor), hit)) {
                additional.add(hit);
            }
        }
        return additional;
    }

    private List<Hit> detect(Detector detector) {
        var hits = detector.detect(text);
        return positions == null ? hits : hits.stream().map(this::original).toList();
    }

    private static DetectionText normalize(String raw, boolean separators) {
        if (raw.codePoints().noneMatch(point -> point > 127 && (invisible(point) || normalizedCodePoint(point) != point))) {
            return new DetectionText(raw, null, null);
        }
        var normalized = new StringBuilder(raw.length());
        int[] positions = new int[raw.length()];
        int[] ends = new int[raw.length()];
        for (int start = 0; start < raw.length();) {
            int point = raw.codePointAt(start);
            int end = start + Character.charCount(point);
            if (separators || !invisible(point)) {
                int mapped = invisible(point) ? ' ' : normalizedCodePoint(point);
                int offset = normalized.length();
                normalized.appendCodePoint(mapped);
                for (int i = offset; i < normalized.length(); i++) {
                    positions[i] = start;
                    ends[i] = end;
                }
            }
            start = end;
        }
        return new DetectionText(normalized.toString(), positions, ends);
    }

    Hit original(Hit hit) {
        return positions == null ? hit : new Hit(hit.type(), positions[hit.start()], ends[hit.end() - 1]);
    }

    private static int normalizedCodePoint(int point) {
        if (point > 127 && Character.isDigit(point)) {
            return '0' + Character.digit(point, 10);
        }
        return switch (point) {
            case 0x2010, 0x2011, 0x2212 -> '-';
            default -> point >= 0xff01 && point <= 0xff5e ? point - 0xfee0 : point;
        };
    }

    @Override
    public String toString() {
        return "DetectionText[length=" + text.length() + "]";
    }

    private static boolean invisible(int point) {
        return point == 0x00ad || point == 0x034f || point == 0x180e || point == 0xfeff
                || point >= 0x200b && point <= 0x200f || point >= 0x202a && point <= 0x202e
                || point >= 0x2060 && point <= 0x2069;
    }
}

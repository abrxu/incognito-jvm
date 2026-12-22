package incognito;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import com.sun.management.ThreadMXBean;

/** Serial rule cost on bilingual or Spanish synthetic messages. Repeatability is not an accuracy check. */
public final class RulesBenchmark {
    private static final Pattern MARK = Pattern.compile("⟦[A-Z][A-Z0-9_]{0,47}:([^⟦⟧]+)⟧");
    private static final Pattern BRACKETED = Pattern.compile("\\[[A-Z][A-Z0-9_]{0,47}\\|([^\\[\\]]+)\\]");

    static Detector detector(String profile) {
        return switch (profile) {
            case "baseline" -> Detector.baseline();
            case "performance" -> DetectionProfile.PERFORMANCE.detector(null);
            case "spanish" -> Detector.spanish();
            case "performance+spanish" -> Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
            default -> throw new IllegalArgumentException("Unknown profile");
        };
    }

    static List<String> inputs(Path fixtures) throws IOException {
        boolean mixed = Files.isDirectory(fixtures);
        var files = mixed ? List.of(fixtures.resolve("pt.txt"), fixtures.resolve("en.txt")) : List.of(fixtures);
        int count = mixed ? 21 : 96;
        var mark = mixed ? MARK : BRACKETED;
        var inputs = new ArrayList<String>();
        for (var file : files) {
            var lines = Files.readAllLines(file);
            if (lines.size() != count) {
                throw new IllegalArgumentException("Expected " + count + " messages in " + file);
            }
            for (var line : lines) {
                String text = mark.matcher(line).replaceAll("$1");
                if (text.isBlank() || text.contains("⟦") || text.contains("⟧")
                        || !mixed && (text.contains("[") || text.contains("]"))) {
                    throw new IllegalArgumentException("Malformed fixture in " + file);
                }
                inputs.add(text);
            }
        }
        return inputs;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3 || Integer.parseInt(args[2]) < 1) {
            throw new IllegalArgumentException("Expected mixed-directory|spanish.txt "
                    + "baseline|performance|spanish|performance+spanish positive-cycles");
        }
        var detector = detector(args[1]);
        var inputs = inputs(Path.of(args[0]));
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemorySupported() || !bean.isThreadAllocatedMemoryEnabled()) {
            throw new IllegalStateException("Thread allocation counters required");
        }
        var expected = inputs.stream().map(detector::detect).toList();
        var timings = new long[Math.multiplyExact(Integer.parseInt(args[2]), inputs.size())];
        for (int i = 0; i < 100 * inputs.size(); i++) {
            int index = i % inputs.size();
            if (!detector.detect(inputs.get(index)).equals(expected.get(index))) {
                throw new AssertionError("Inconsistent warm-up");
            }
        }
        long allocated = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < timings.length; i++) {
            int index = i % inputs.size();
            String text = inputs.get(index);
            long start = System.nanoTime();
            var hits = detector.detect(text);
            timings[i] = System.nanoTime() - start;
            if (!hits.equals(expected.get(index))) {
                throw new AssertionError("Inconsistent detection");
            }
        }
        allocated = bean.getCurrentThreadAllocatedBytes() - allocated;
        Arrays.sort(timings);
        System.out.println("detector samples p50_ns p95_ns allocated_bytes_per_call");
        System.out.printf("%s %d %d %d %d%n", args[1], timings.length, timings[(timings.length - 1) / 2],
                timings[(int) ((timings.length * 95L - 1) / 100)], allocated / timings.length);
    }
}

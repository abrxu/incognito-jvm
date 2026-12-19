package incognito;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import com.sun.management.ThreadMXBean;

/** Serial rule cost on the bilingual synthetic fixtures. Repeatability is not an accuracy check. */
public final class RulesBenchmark {
    private static final Pattern MARK = Pattern.compile("⟦[A-Z][A-Z0-9_]{0,47}:([^⟦⟧]+)⟧");

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || Integer.parseInt(args[2]) < 1) {
            throw new IllegalArgumentException("Expected fixtures-directory baseline|performance positive-cycles");
        }
        Detector detector = switch (args[1]) {
            case "baseline" -> Detector.baseline();
            case "performance" -> DetectionProfile.PERFORMANCE.detector(null);
            default -> throw new IllegalArgumentException("Unknown profile");
        };
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemorySupported() || !bean.isThreadAllocatedMemoryEnabled()) {
            throw new IllegalStateException("Thread allocation counters required");
        }
        var inputs = new ArrayList<String>();
        for (var file : List.of("pt.txt", "en.txt")) {
            var lines = Files.readAllLines(Path.of(args[0], file));
            if (lines.size() != 21) {
                throw new IllegalArgumentException("Expected 21 messages per language");
            }
            for (var line : lines) {
                inputs.add(MARK.matcher(line).replaceAll("$1"));
            }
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

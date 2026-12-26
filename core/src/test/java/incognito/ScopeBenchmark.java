package incognito;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.sun.management.ThreadMXBean;

/** Serial, in-memory protection and restoration on synthetic messages. No provider calls. */
public final class ScopeBenchmark {
    private static final ThreadMXBean ALLOCATION = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    private record Sample(String text, Detector detector, int expectedHits) {
        Sample(String text, Detector detector) {
            this(text, detector, detector.detect(text).size());
        }

        static Sample precomputed(String text, Detector detector) {
            var hits = detector.detect(text);
            return new Sample(text, ignored -> hits, hits.size());
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2 || Integer.parseInt(args[1]) < 1) {
            throw new IllegalArgumentException("Expected mixed-directory positive-cycles");
        }
        if (!ALLOCATION.isThreadAllocatedMemorySupported() || !ALLOCATION.isThreadAllocatedMemoryEnabled()) {
            throw new IllegalStateException("Thread allocation counters required");
        }
        var mixed = RulesBenchmark.inputs(Path.of(args[0]));
        int cycles = Integer.parseInt(args[1]);
        var baseline = Detector.baseline();
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        System.out.println("workload operation samples tokens p50_ns p95_ns p99_ns ops_per_s bytes_per_op");
        measure("plain", List.of(new Sample("The public schedule is ready. ".repeat(12), baseline)), 10000,
                Math.multiplyExact(cycles, 250));
        measure("single", List.of(new Sample("Contact: desk@example.org.", baseline)), 10000,
                Math.multiplyExact(cycles, 250));
        measure("dense", List.of(new Sample("Ana@example.org 000.000.000-00 ".repeat(16), baseline)), 2000,
                Math.multiplyExact(cycles, 25));
        measure("mixed", mixed.stream().map(text -> new Sample(text, baseline)).toList(), 100, cycles);
        measure("precomputed", mixed.stream().map(text -> Sample.precomputed(text, rules)).toList(), 100, cycles);
        measure("performance", mixed.stream().map(text -> new Sample(text, rules)).toList(), 100, cycles);
    }

    private static void measure(String name, List<Sample> inputs, int warmup, int cycles) {
        int count = Math.multiplyExact(inputs.size(), cycles);
        long[] protect = new long[count];
        long[] restore = new long[count];
        long protectionBytes = 0, restorationBytes = 0, tokens = 0;
        for (int i = -warmup * inputs.size(); i < count; i++) {
            var input = inputs.get(Math.floorMod(i, inputs.size()));
            try (var scope = new Scope()) {
                long before = ALLOCATION.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                var result = scope.detectAndProtect(input.text(), input.detector());
                long protectedIn = System.nanoTime() - start;
                long allocated = ALLOCATION.getCurrentThreadAllocatedBytes() - before;
                if (result.tokens().size() != input.expectedHits()) {
                    throw new AssertionError("Inconsistent hit count");
                }
                var allowed = Set.copyOf(result.tokens());
                before = ALLOCATION.getCurrentThreadAllocatedBytes();
                start = System.nanoTime();
                var restored = scope.restore(result.text(), allowed);
                long restoredIn = System.nanoTime() - start;
                long restoredBytes = ALLOCATION.getCurrentThreadAllocatedBytes() - before;
                if (!input.text().equals(restored) || allowed.size() != result.tokens().size()) {
                    throw new AssertionError("Round trip or token uniqueness failed");
                }
                if (i >= 0) {
                    tokens += allowed.size();
                    protect[i] = protectedIn;
                    restore[i] = restoredIn;
                    protectionBytes += allocated;
                    restorationBytes += restoredBytes;
                }
            }
        }
        report(name, "protect", protect, tokens, protectionBytes);
        report(name, "restore", restore, tokens, restorationBytes);
    }

    private static void report(String workload, String operation, long[] times, long tokens, long bytes) {
        Arrays.sort(times);
        int n = times.length;
        System.out.printf(Locale.ROOT, "%s %s %d %d %d %d %d %.0f %d%n", workload, operation, n, tokens,
                times[(n - 1) / 2], times[(int) ((n * 95L - 1) / 100)], times[(int) ((n * 99L - 1) / 100)],
                n * 1e9 / Arrays.stream(times).sum(), bytes / n);
    }
}

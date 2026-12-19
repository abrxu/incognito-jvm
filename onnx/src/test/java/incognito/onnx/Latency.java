package incognito.onnx;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.Detector;

final class Latency {

    static void memory(String phase) throws InterruptedException {
        String resident = "unavailable";
        try {
            var ps = new ProcessBuilder("ps", "-o", "rss=", "-p", Long.toString(ProcessHandle.current().pid())).start();
            var output = new String(ps.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            if (ps.waitFor() == 0) {
                resident = Long.parseLong(output) / 1024 + " MiB";
            }
        }
        catch (IOException | NumberFormatException ignored) {
            resident = "unavailable";
        }
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        System.out.printf("%s: RSS=%s heap-used=%d MiB heap-committed=%d MiB%n", phase, resident,
                heap.getUsed() >> 20, heap.getCommitted() >> 20);
    }

    static void measure(String name, Detector detector, List<Corpus.Example> examples) throws Exception {
        for (int i = 0; i < 20; i++) {
            detector.detect(examples.get(i).text());
        }
        for (int concurrency : new int[] {1, 4}) {
            int calls = 2 * examples.size();
            var latencies = new long[calls];
            var index = new AtomicInteger();
            var ready = new CountDownLatch(concurrency);
            var release = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(concurrency)) {
                var tasks = new java.util.ArrayList<Future<Integer>>();
                for (int worker = 0; worker < concurrency; worker++) {
                    tasks.add(pool.submit(() -> {
                        int detections = 0;
                        ready.countDown();
                        release.await();
                        int current;
                        while ((current = index.getAndIncrement()) < calls) {
                            String text = examples.get(current % examples.size()).text();
                            long start = System.nanoTime();
                            detections += detector.detect(text).size();
                            latencies[current] = System.nanoTime() - start;
                        }
                        return detections;
                    }));
                }
                ready.await();
                long start = System.nanoTime();
                release.countDown();
                int count = 0;
                for (var task : tasks) {
                    count += task.get();
                }
                long elapsed = System.nanoTime() - start;
                Arrays.sort(latencies);
                System.out.printf(Locale.ROOT,
                        "%s workers=%d calls=%d hits=%d p50=%.3fms p95=%.3fms max=%.3fms throughput=%.1f/s%n",
                        name, concurrency, calls, count, latencies[calls / 2 - 1] / 1e6,
                        latencies[(int) Math.ceil(calls * 0.95) - 1] / 1e6, latencies[calls - 1] / 1e6,
                        calls * 1e9 / elapsed);
            }
        }
    }
}

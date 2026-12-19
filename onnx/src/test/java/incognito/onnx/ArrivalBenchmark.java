package incognito.onnx;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import incognito.DetectionProfile;
import incognito.Detector;

import static incognito.onnx.ConcurrencyBenchmark.percentile;

public final class ArrivalBenchmark {

    private static final long SECOND = 1_000_000_000L;

    public static void main(String[] args) throws Exception {
        if (args.length != 6 && args.length != 8) {
            throw new IllegalArgumentException("Expected (pt|en) directory parallelism rate seconds workers "
                    + "[max-pending timeout-ms]");
        }
        int parallelism = Integer.parseInt(args[2]);
        int rate = Integer.parseInt(args[3]);
        int seconds = Integer.parseInt(args[4]);
        int limit = Integer.parseInt(args[5]);
        if (rate <= 0 || seconds <= 0 || limit <= 0 || parallelism <= 0) {
            throw new IllegalArgumentException("Rate, seconds, parallelism and limit must be positive");
        }
        var inputs = ConcurrencyBenchmark.inputs(args[0]);
        var limits = args.length == 6 ? new InferenceLimits(parallelism)
                : new InferenceLimits(parallelism, Integer.parseInt(args[6]), Duration.ofMillis(Long.parseLong(args[7])));
        var directory = Path.of(args[1]);
        try (var model = args[0].equals("pt") ? new PtBrDetector(directory, limits)
                : new EnglishDetector(directory, limits)) {
            var detector = DetectionProfile.BALANCED.detector(model);
            System.out.printf("language=%s parallelism=%d inputs=%d maxPending=%d timeoutMs=%d processors=%d%n",
                    args[0], parallelism, inputs.size(), limits.maxPendingInferences(), limits.queueTimeout().toMillis(),
                    Runtime.getRuntime().availableProcessors());
            measure(detector, inputs, rate, seconds, limit);
        }
    }

    static void measure(Detector detector, List<String> inputs, int rate, int seconds, int limit) throws InterruptedException {
        var reference = inputs.stream().map(detector::detect).toList();
        var elapsed = new long[Math.multiplyExact(rate, seconds)];
        var dropped = new AtomicInteger();
        var full = new AtomicInteger();
        var timeouts = new AtomicInteger();
        var mismatches = new AtomicInteger();
        var errors = new AtomicInteger();
        long lag = 0;
        Latency.memory("warm");
        long cpuWindowStart = System.nanoTime();
        var cpuStart = ProcessHandle.current().info().totalCpuDuration();
        long start;
        try (var pool = new ThreadPoolExecutor(limit, limit, 0, TimeUnit.SECONDS, new SynchronousQueue<>(),
                (task, executor) -> dropped.incrementAndGet())) {
            pool.prestartAllCoreThreads();
            start = System.nanoTime() + 50_000_000L;
            for (int i = 0; i < elapsed.length; i++) {
                long scheduled = start + i * SECOND / rate;
                long wait;
                while ((wait = scheduled - System.nanoTime()) > 0) {
                    LockSupport.parkNanos(wait);
                    if (Thread.interrupted()) {
                        throw new InterruptedException();
                    }
                }
                lag = Math.max(lag, -wait);
                int slot = i;
                int input = i % inputs.size();
                pool.execute(() -> {
                    try {
                        var hits = detector.detect(inputs.get(input));
                        elapsed[slot] = System.nanoTime() - scheduled;
                        if (!hits.equals(reference.get(input))) {
                            mismatches.incrementAndGet();
                        }
                    }
                    catch (InferenceRejectedException rejected) {
                        switch (rejected.outcome()) {
                            case QUEUE_FULL -> full.incrementAndGet();
                            case TIMEOUT -> timeouts.incrementAndGet();
                            default -> errors.incrementAndGet();
                        }
                    }
                    catch (RuntimeException failure) {
                        errors.incrementAndGet();
                    }
                });
            }
        }
        long duration = Math.max(seconds * SECOND, System.nanoTime() - start);
        var cpuEnd = ProcessHandle.current().info().totalCpuDuration();
        long cpuWindow = System.nanoTime() - cpuWindowStart;
        var completed = Arrays.stream(elapsed).filter(time -> time > 0).sorted().toArray();
        System.out.printf(Locale.ROOT, "rate=%d seconds=%d limit=%d attempts=%d completed=%d dropped=%d "
                        + "queueFull=%d timeouts=%d errors=%d mismatches=%d completed/s=%.2f drain=%.3fms maxLag=%.3fms "
                        + "p50=%.3fms p95=%.3fms p99=%.3fms%n",
                rate, seconds, limit, elapsed.length, completed.length, dropped.get(), full.get(), timeouts.get(),
                errors.get(), mismatches.get(),
                completed.length * 1e9 / duration, (duration - seconds * SECOND) / 1e6, lag / 1e6,
                percentile(completed, 50), percentile(completed, 95), percentile(completed, 99));
        if (cpuStart.isPresent() && cpuEnd.isPresent() && completed.length > 0) {
            long cpu = cpuEnd.get().minus(cpuStart.get()).toNanos();
            System.out.printf(Locale.ROOT, "cpu-ms/completed=%.3f mean-cores=%.2f%n",
                    cpu / 1e6 / completed.length, (double) cpu / cpuWindow);
        }
        Latency.memory("drained");
        int rejected = dropped.get() + full.get() + timeouts.get();
        if (completed.length + rejected != elapsed.length || errors.get() != 0 || mismatches.get() != 0) {
            throw new IllegalStateException("Detection failed or differed from serial reference");
        }
    }
}

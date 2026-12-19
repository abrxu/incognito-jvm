package incognito.onnx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.DetectionProfile;
import incognito.Detector;

public final class ConcurrencyBenchmark {

    public static void main(String[] args) throws Exception {
        if (args.length != 6) {
            throw new IllegalArgumentException("Expected language model-directory parallelism callers passes copies");
        }
        var texts = inputs(args[0]);
        var directory = Path.of(args[1]);
        int parallelism = Integer.parseInt(args[2]);
        int callers = Integer.parseInt(args[3]);
        int passes = Integer.parseInt(args[4]);
        int copies = Integer.parseInt(args[5]);
        if (parallelism < 1 || callers < 1 || passes < 1 || copies < 1 || copies > callers) {
            throw new IllegalArgumentException("Use positive counts and at least one caller per copy");
        }
        var models = new ArrayList<WordPieceDetector>();
        System.out.printf("language=%s parallelism=%d callers=%d copies=%d%n", args[0], parallelism, callers, copies);
        Latency.memory("before");
        try {
            for (int i = 0; i < copies; i++) {
                models.add(model(args[0], directory, parallelism));
            }
            var detectors = models.stream().map(DetectionProfile.BALANCED::detector).toList();
            var reference = texts.stream().map(detectors.getFirst()::detect).toList();
            for (var detector : detectors.subList(1, copies)) {
                if (!texts.stream().map(detector::detect).toList().equals(reference)) {
                    throw new IllegalStateException("Different result from another session");
                }
            }
            Latency.memory("warm");
            measure(detectors, texts, reference, callers, passes);
            Latency.memory("after");
        }
        finally {
            models.forEach(WordPieceDetector::close);
        }
    }

    static List<String> inputs(String language) throws IOException {
        if (!List.of("pt", "en").contains(language)) {
            throw new IllegalArgumentException("Choose pt or en");
        }
        int window = Integer.parseInt(System.getProperty("incognito.benchmark.messages", "1"));
        if (window < 1 || window > 8) {
            throw new IllegalArgumentException("Choose 1 to 8 messages per input");
        }
        var texts = new ArrayList<String>();
        for (var file : LongTurnTests.files(Path.of("onnx/src/test/resources/long-turns", language))) {
            var messages = LongTurnTests.rows(file).stream().filter(row -> !row.expected().isEmpty())
                    .map(Corpus.Example::text).toList();
            for (int i = 0; i < messages.size(); i++) {
                var input = new StringJoiner(" ");
                for (int j = 0; j < window; j++) {
                    input.add(messages.get((i + j) % messages.size()));
                }
                texts.add(input.toString());
            }
        }
        if (texts.size() != 102) {
            throw new IllegalStateException("Expected 102 positive inputs");
        }
        var lengths = texts.stream().mapToInt(String::length).summaryStatistics();
        System.out.printf(Locale.ROOT, "messages=%d min=%d mean=%.1f max=%d%n",
                window, lengths.getMin(), lengths.getAverage(), lengths.getMax());
        return texts;
    }

    static WordPieceDetector model(String language, Path directory, int parallelism) {
        if (language.equals("pt")) {
            return parallelism == 1 ? new PtBrDetector(directory) : new PtBrDetector(directory, parallelism);
        }
        return parallelism == 1 ? new EnglishDetector(directory) : new EnglishDetector(directory, parallelism);
    }

    private static void measure(List<Detector> detectors, List<String> texts, List<List<Detector.Hit>> reference,
            int callers, int passes) throws Exception {
        var elapsed = new long[Math.multiplyExact(passes, texts.size())];
        var cursor = new AtomicInteger();
        var ready = new CountDownLatch(callers);
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<Future<Void>>();
        try (var pool = Executors.newFixedThreadPool(callers)) {
            for (int i = 0; i < callers; i++) {
                var detector = detectors.get(i % detectors.size());
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    int index;
                    while ((index = cursor.getAndIncrement()) < elapsed.length) {
                        int input = index % texts.size();
                        long begin = System.nanoTime();
                        var hits = detector.detect(texts.get(input));
                        elapsed[index] = System.nanoTime() - begin;
                        if (!hits.equals(reference.get(input))) {
                            throw new IllegalStateException("Detection differed from the serial reference");
                        }
                    }
                    return null;
                }));
            }
            ready.await();
            long begin = System.nanoTime();
            start.countDown();
            for (var task : tasks) {
                task.get();
            }
            long duration = System.nanoTime() - begin;
            Arrays.sort(elapsed);
            System.out.printf(Locale.ROOT, "completed=%d completed/s=%.2f p50=%.3fms p95=%.3fms p99=%.3fms%n",
                    elapsed.length, elapsed.length * 1e9 / duration,
                    percentile(elapsed, 50), percentile(elapsed, 95), percentile(elapsed, 99));
        }
    }

    static double percentile(long[] sorted, int p) {
        return sorted.length == 0 ? Double.NaN : sorted[(int) ((sorted.length * (long) p - 1) / 100)] / 1e6;
    }
}

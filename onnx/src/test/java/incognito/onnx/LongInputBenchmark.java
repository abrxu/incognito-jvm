package incognito.onnx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import incognito.DetectionProfile;
import incognito.Detector;

import static incognito.onnx.ConcurrencyBenchmark.percentile;

public final class LongInputBenchmark {

    private static final String EMAIL = "last@example.org";

    public static void main(String[] args) throws Exception {
        if ((args.length != 3 && args.length != 4) || !List.of("pt", "en").contains(args[0])) {
            throw new IllegalArgumentException("Expected (pt|en) model-directory samples [intra-op-threads]");
        }
        var directory = Path.of(args[1]);
        int samples = Integer.parseInt(args[2]);
        if (samples < 1) {
            throw new IllegalArgumentException("Expected a positive sample count");
        }
        var limits = new InferenceLimits(1);
        if (args.length == 4) {
            limits = limits.withIntraOpThreads(Integer.parseInt(args[3]));
        }
        var tokenizer = new CasedWordPiece(Files.readAllLines(directory.resolve("vocab.txt")));
        var conversations = new ArrayList<String>();
        for (var file : LongTurnTests.files(Path.of("onnx/src/test/resources/long-turns", args[0]))) {
            conversations.add(String.join(" ", LongTurnTests.rows(file).stream().map(Corpus.Example::text).toList()));
        }
        if (conversations.size() != 3) {
            throw new IllegalStateException("Expected three synthetic conversations");
        }
        try (var model = args[0].equals("pt") ? new PtBrDetector(directory, limits)
                : new EnglishDetector(directory, limits)) {
            System.out.printf("language=%s inputs=%d intraOpThreads=%d%n",
                    args[0], conversations.size(), model.intraOpThreads());
            var detector = DetectionProfile.BALANCED.detector(model);
            Latency.memory("loaded");
            for (int pieces : new int[] {32, 128, 256, 384, 510}) {
                var texts = conversations.stream().map(text -> fit(text, tokenizer, pieces)).toList();
                var lengths = texts.stream().mapToInt(String::length).summaryStatistics();
                System.out.printf(Locale.ROOT, "pieces=%d min=%d mean=%.1f max=%d%n",
                        pieces, lengths.getMin(), lengths.getAverage(), lengths.getMax());
                measure("tokenize", texts, tokenizer::encode, 120, Math.max(samples, 300));
                var reference = measure("balanced", texts, detector::detect, pieces == 32 ? 12 : 3, samples);
                for (int i = 0; i < texts.size(); i++) {
                    int end = texts.get(i).length();
                    if (reference.get(i).stream().noneMatch(hit -> hit.start() <= end - EMAIL.length() && hit.end() == end)) {
                        throw new IllegalStateException("Missing trailing email coverage");
                    }
                }
                Latency.memory("measured");
                if (pieces == 510) {
                    checkLimit(detector, texts, reference);
                }
            }
        }
    }

    private static String fit(String thread, CasedWordPiece tokenizer, int pieces) {
        int remaining = pieces - tokenizer.encode(EMAIL).size();
        var text = new StringBuilder();
        for (var word : thread.split("\\s+")) {
            int size = tokenizer.encode(word).size();
            if (size > remaining) {
                break;
            }
            text.append(word).append(' ');
            remaining -= size;
        }
        var input = text.append(". ".repeat(remaining)).append(EMAIL).toString();
        if (tokenizer.encode(input).size() != pieces) {
            throw new IllegalStateException("Unexpected token count");
        }
        return input;
    }

    private static <T> List<T> measure(String phase, List<String> texts, Function<String, T> operation,
            int warmup, int samples) {
        var reference = texts.stream().map(operation).toList();
        var times = new long[samples];
        for (int i = 0; i < warmup + samples; i++) {
            int index = i % texts.size();
            var text = texts.get(index);
            long start = System.nanoTime();
            var result = operation.apply(text);
            long duration = System.nanoTime() - start;
            if (!result.equals(reference.get(index))) {
                throw new IllegalStateException("Output differs from reference");
            }
            if (i >= warmup) {
                times[i - warmup] = duration;
            }
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT, "phase=%s samples=%d completed/s=%.2f p50=%.6fms p95=%.6fms%n",
                phase, samples, samples * 1e9 / Arrays.stream(times).sum(), percentile(times, 50), percentile(times, 95));
        return reference;
    }

    private static void checkLimit(Detector detector, List<String> texts, List<List<Detector.Hit>> reference) {
        for (int i = 0; i < texts.size(); i++) {
            try {
                detector.detect(". " + texts.get(i));
                throw new IllegalStateException("Oversized input was accepted");
            }
            catch (IllegalArgumentException error) {
                if (!"Input exceeds model limit".equals(error.getMessage())) {
                    throw new IllegalStateException("Unexpected rejection");
                }
            }
            if (!detector.detect(texts.get(i)).equals(reference.get(i))) {
                throw new IllegalStateException("Detector did not recover");
            }
        }
        System.out.printf("pieces=511 rejected=%d recovered=%d%n", texts.size(), texts.size());
    }
}

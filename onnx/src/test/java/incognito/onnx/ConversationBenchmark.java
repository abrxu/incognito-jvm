package incognito.onnx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;

public final class ConversationBenchmark {

    private static final int TURNS = 100;
    private static final int CHATS = 8;

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 3 || !List.of("pt", "en").contains(args[0])) {
            throw new IllegalArgumentException("Expected pt or en [model-directory [threads-directory]]");
        }
        boolean pt = args[0].equals("pt");
        var profile = args.length == 1 ? DetectionProfile.PERFORMANCE : DetectionProfile.BALANCED;
        String[] prefixes = pt
                ? new String[] {"Envie o extrato para ", "O laudo vai para ", "Contato da matrícula: ", "Recibo para "}
                : new String[] {"Send the statement to ", "Send lab results to ", "Enrollment email: ", "Receipt for "};
        var inputs = new String[TURNS];
        for (int i = 0; i < TURNS; i++) {
            inputs[i] = prefixes[i % prefixes.length] + "desk" + (1000 + i) + "@example.org";
        }
        Latency.memory("before");
        long start = System.nanoTime();
        try (WordPieceDetector model = args.length == 1 ? null :
                pt ? new PtBrDetector(Path.of(args[1])) : new EnglishDetector(Path.of(args[1]))) {
            var detector = profile.detector(model);
            System.out.printf(Locale.ROOT, "language=%s profile=%s setup=%.1fms%n",
                    args[0], profile, (System.nanoTime() - start) / 1e6);
            Latency.memory("loaded");
            run(detector, inputs, new long[TURNS], 0);
            Latency.memory("warm");
            if (args.length == 3) {
                measureThreads(detector, Path.of(args[2]));
                Latency.memory("threads");
                return;
            }
            for (int workers : List.of(1, 4)) {
                measure(detector, inputs, workers);
                Latency.memory("workers=" + workers);
            }
        }
        Latency.memory("closed");
    }

    private static void measureThreads(Detector detector, Path directory) throws Exception {
        var threads = new ArrayList<List<String>>();
        for (var file : LongTurnTests.files(directory)) {
            var inputs = LongTurnTests.rows(file).stream().filter(row -> !row.expected().isEmpty())
                    .map(Corpus.Example::text).toList();
            threads.add(inputs);
        }
        int count = threads.stream().mapToInt(List::size).sum();
        if (count == 0) {
            throw new IllegalArgumentException("No positive turns found");
        }
        var elapsed = new long[count * 3];
        int index = 0;
        int blocked = 0;
        long start = System.nanoTime();
        for (int repetition = 0; repetition < 3; repetition++) {
            for (var inputs : threads) {
                try (var chat = new Conversation(inputs.size(), 1024)) {
                    for (var input : inputs) {
                        long begin = System.nanoTime();
                        try (var turn = chat.begin()) {
                            turn.protect(input, detector, List.of());
                            turn.replay(4, Conversation.HistoryView.AS_RECORDED);
                            turn.commit();
                        }
                        catch (IllegalStateException rejection) {
                            if (!"History contains an unprotected reference".equals(rejection.getMessage())) {
                                throw rejection;
                            }
                            blocked++;
                        }
                        elapsed[index++] = System.nanoTime() - begin;
                    }
                }
            }
        }
        report(elapsed, 1, start);
        System.out.printf("committed=%d blockedHistory=%d%n", elapsed.length - blocked, blocked);
    }

    private static void measure(Detector detector, String[] inputs, int workers) throws Exception {
        var elapsed = new long[TURNS * CHATS];
        var ready = new CountDownLatch(workers);
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<Future<?>>();
        try (var pool = Executors.newFixedThreadPool(workers)) {
            for (int i = 0; i < workers; i++) {
                int worker = i;
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int chat = worker; chat < CHATS; chat += workers) {
                        run(detector, inputs, elapsed, chat * TURNS);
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
            report(elapsed, workers, begin);
        }
    }

    private static void report(long[] elapsed, int workers, long begin) {
        double seconds = (System.nanoTime() - begin) / 1e9;
        Arrays.sort(elapsed);
        System.out.printf(Locale.ROOT, "workers=%d turns=%d p50=%.3fms p95=%.3fms p99=%.3fms max=%.3fms turns/s=%.1f%n",
                workers, elapsed.length, percentile(elapsed, 50), percentile(elapsed, 95),
                percentile(elapsed, 99), elapsed[elapsed.length - 1] / 1e6, elapsed.length / seconds);
    }

    private static double percentile(long[] sorted, int p) {
        return sorted[(int) Math.ceil(sorted.length * p / 100.0) - 1] / 1e6;
    }

    private static void run(Detector detector, String[] inputs, long[] elapsed, int offset) {
        try (var chat = new Conversation(TURNS, 1024)) {
            for (int i = 0; i < inputs.length; i++) {
                long begin = System.nanoTime();
                try (var turn = chat.begin()) {
                    var output = turn.protect(inputs[i], detector, List.of());
                    var history = turn.replay(4, Conversation.HistoryView.AS_RECORDED);
                    if (output.contains("desk") || output.contains("@") || output.contains("example.org")
                            || history.size() != Math.min(4, i)) {
                        throw new IllegalStateException("Unexpected protection or history");
                    }
                    turn.commit();
                }
                elapsed[offset + i] = System.nanoTime() - begin;
            }
        }
    }
}

package incognito;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.List;

import com.sun.management.ThreadMXBean;

public final class ReplayBenchmark {
    private static final Detector RULES = Detector.baseline();
    private static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final int SAMPLES = 2000;

    private static void append(Conversation chat, String message) {
        try (var turn = chat.begin()) {
            turn.protect(message, RULES, List.of());
            turn.commit();
        }
    }

    public static void main(String[] args) {
        if (!BEAN.isThreadAllocatedMemorySupported() || !BEAN.isThreadAllocatedMemoryEnabled()) {
            throw new IllegalStateException("Thread allocation counters required");
        }
        System.out.println("references window p50_ns p95_ns allocated_bytes_per_replay");
        for (int keys : new int[] {1, 100}) {
            try (var chat = new Conversation(101, 1024)) {
                for (int i = 0; i < 100; i++) {
                    append(chat, "Receipt for desk" + (1000 + i % keys) + "@example.org is ready.");
                }
                try (var turn = chat.begin()) {
                    turn.protect("Receipt for desk1000@example.org is ready.", RULES, List.of());
                    for (int window : new int[] {4, 20}) {
                        var expected = chat.history().subList(100 - window, 100);
                        for (int i = 0; i < 1500; i++) {
                            if (!expected.equals(turn.replay(window, Conversation.HistoryView.AS_RECORDED))) {
                                throw new AssertionError();
                            }
                        }
                        var timings = new long[SAMPLES];
                        long allocated = BEAN.getCurrentThreadAllocatedBytes();
                        for (int i = 0; i < SAMPLES; i++) {
                            long then = System.nanoTime();
                            var result = turn.replay(window, Conversation.HistoryView.AS_RECORDED);
                            timings[i] = System.nanoTime() - then;
                            if (!result.equals(expected)) {
                                throw new AssertionError();
                            }
                        }
                        allocated = BEAN.getCurrentThreadAllocatedBytes() - allocated;
                        Arrays.sort(timings);
                        System.out.printf("%d %d %d %d %d%n", keys, window, timings[SAMPLES / 2],
                                timings[SAMPLES * 95 / 100], allocated / SAMPLES);
                    }
                }
            }
        }
    }
}

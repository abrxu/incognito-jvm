package example.reference;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.onnx.EnglishDetector;
import incognito.onnx.PtBrDetector;
import incognito.springai.DispatchRejectedException;
import incognito.springai.IncognitoAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

public final class MixedLoad {

    private static final Pattern MARK = Pattern.compile("⟦([A-Z][A-Z0-9_]{0,47}):([^⟦⟧]+)⟧");
    private static final Pattern TOKEN = Pattern.compile("<([A-Z][A-Z0-9_]{0,47}):[0-9a-f]{32}>");
    private static final List<String> SIZES = List.of("short", "medium", "long");

    record Input(String text, String template, int size) {

        static Input parse(String line) {
            String text = MARK.matcher(line).replaceAll("$2");
            String template = MARK.matcher(line).replaceAll("<$1>");
            if (!template.contains("<EMAIL>") || text.matches(".*[⟦⟧<>].*")) {
                throw new IllegalArgumentException("Invalid synthetic fixture");
            }
            int words = text.split("\\s+").length;
            return new Input(text, template, words < 30 ? 0 : words < 100 ? 1 : 2);
        }
    }

    static final class LocalModel implements ChatModel {

        private volatile String template;
        private volatile String previous;
        private volatile List<String> received = List.of();

        void expect(Input input, List<String> history) {
            template = input.template();
            previous = history.isEmpty() ? null : history.getLast();
            received = List.of();
        }

        boolean approve(String candidate) {
            return candidate.equals(previous) || matchesTemplate(candidate, template);
        }

        static boolean matchesTemplate(String candidate, String template) {
            return !TOKEN.matcher(candidate).replaceAll("").contains("<")
                    && TOKEN.matcher(candidate).replaceAll("<$1>").equals(template);
        }

        private void accept(Prompt prompt) {
            var messages = prompt.getInstructions();
            if (!received.isEmpty() || messages.size() != (previous == null ? 1 : 2)
                    || !messages.stream().allMatch(UserMessage.class::isInstance)
                    || previous != null && !previous.equals(messages.getFirst().getText())
                    || !matchesTemplate(messages.getLast().getText(), template)) {
                throw new IllegalStateException("Unexpected model dispatch");
            }
            received = messages.stream().map(Message::getText).toList();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            accept(prompt);
            return response("OK", true);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            accept(prompt);
            return Flux.just(response("O", false), response("K", true));
        }

        private static ChatResponse response(String text, boolean stop) {
            var message = new AssistantMessage(text);
            return new ChatResponse(List.of(stop
                    ? new Generation(message, ChatGenerationMetadata.builder().finishReason("STOP").build())
                    : new Generation(message)));
        }
    }

    static final class Lane {

        private final String language;
        private final List<Input> inputs;
        private final LocalModel model;
        private final ChatClient client;
        private final boolean[] approved;

        Lane(String language, List<Input> inputs, Detector detector) {
            this.language = language;
            this.inputs = inputs;
            model = new LocalModel();
            approved = new boolean[inputs.size()];
            client = IncognitoAdvisor.builder(model, detector, model::approve).build();
        }

        boolean exchange(Conversation conversation, Input input, boolean stream) {
            var before = conversation.history();
            model.expect(input, before);
            var request = client.prompt().user(input.text()).advisors(IncognitoAdvisor.withHistory(conversation, 1));
            try {
                String answer = stream
                        ? request.stream().content().reduce("", String::concat).block(Duration.ofSeconds(30))
                        : request.call().content();
                var after = conversation.history();
                if (!"OK".equals(answer) || after.size() != before.size() + 1
                        || !after.subList(0, before.size()).equals(before)
                        || !model.received.equals(after.subList(Math.max(0, after.size() - 2), after.size()))
                        || !input.template().equals(TOKEN.matcher(after.getLast()).replaceAll("<$1>"))) {
                    throw new IllegalStateException("Incorrect answer, history or message");
                }
                return true;
            }
            catch (DispatchRejectedException error) {
                if (error.reason() != DispatchRejectedException.Reason.REVIEW_DENIED
                        || !model.received.isEmpty() || !before.equals(conversation.history())) {
                    throw error;
                }
                return false;
            }
        }

        private void cycle(int pass, Window window) {
            for (int start = 0; start < inputs.size(); start += 3) {
                try (var conversation = new Conversation(3, 128)) {
                    for (int i = start; i < start + 3; i++) {
                        boolean stream = (pass + i) % 2 == 0;
                        long begin = System.nanoTime();
                        boolean ok = exchange(conversation, inputs.get(i), stream);
                        long elapsed = System.nanoTime() - begin;
                        if (window != null) {
                            if (ok != approved[i]) {
                                throw new IllegalStateException("Unexpected outcome at " + language + " line " + (i + 1));
                            }
                            window.record(inputs.get(i).size(), stream, ok, elapsed);
                        }
                        else {
                            approved[i] = ok;
                            System.err.printf("warmup %s line=%d outcome=%s%n", language, i + 1,
                                    ok ? "accepted" : "review_denied");
                        }
                    }
                }
            }
        }

        void warmUp() {
            if (inputs.size() != 21) {
                throw new IllegalStateException("Expected seven three-turn conversations");
            }
            cycle(0, null);
            for (int size = 0; size < SIZES.size(); size++) {
                int control = inputs.size() - 3 + size;
                if (!approved[control] || inputs.get(control).size() != size) {
                    throw new IllegalStateException("Expected the complete control conversation for " + language);
                }
            }
        }

        void run(long start, long duration) {
            long end = start + duration;
            long boundary = Math.min(start + TimeUnit.MINUTES.toNanos(1), end);
            long previous = start;
            int pass = 0;
            var window = new Window();
            while (!Thread.currentThread().isInterrupted()) {
                cycle(++pass, window);
                long now = System.nanoTime();
                if (now >= boundary) {
                    window.write(language, now - start, now - previous);
                    if (now >= end) {
                        return;
                    }
                    previous = now;
                    boundary = Math.min(boundary + TimeUnit.MINUTES.toNanos(1), end);
                    window = new Window();
                }
            }
            throw new IllegalStateException("Interrupted before the end of the run");
        }
    }

    private static final class Window {

        private final List<List<Long>> durations = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        private final int[] calls = new int[3];
        private final int[] streams = new int[3];
        private final int[] denied = new int[3];

        void record(int size, boolean stream, boolean ok, long elapsed) {
            durations.get(size).add(elapsed);
            if (!ok) {
                denied[size]++;
            }
            else if (stream) {
                streams[size]++;
            }
            else {
                calls[size]++;
            }
        }

        void write(String language, long elapsed, long interval) {
            var memory = ManagementFactory.getMemoryMXBean();
            var threads = ManagementFactory.getThreadMXBean();
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            var collectors = ManagementFactory.getGarbageCollectorMXBeans();
            long heap = memory.getHeapMemoryUsage().getUsed();
            long gc = collectors.stream().mapToLong(c -> c.getCollectionTime()).sum();
            long rss = rssKiB();
            int live = threads.getThreadCount();
            double cpu = os.getProcessCpuTime() / 1e9;
            for (int i = 0; i < durations.size(); i++) {
                var values = durations.get(i);
                Collections.sort(values);
                System.out.printf(Locale.ROOT,
                        "%s,%.3f,%.3f,%s,%d,%d,%d,%d,%.3f,%.3f,%.3f,%.2f,%.2f,%d,%d,%.3f%n",
                        language, elapsed / 1e9, interval / 1e9, SIZES.get(i), values.size(), calls[i], streams[i],
                        denied[i], percentile(values, 50), percentile(values, 95), percentile(values, 99),
                        heap / 1048576.0, rss / 1024.0, live, gc, cpu);
            }
            if (System.out.checkError()) {
                throw new IllegalStateException("Cannot write benchmark results");
            }
        }

        private static long rssKiB() {
            try {
                return Files.readAllLines(Path.of("/proc/self/status")).stream()
                        .filter(line -> line.startsWith("VmRSS:"))
                        .mapToLong(line -> Long.parseLong(line.split("\\s+")[1])).findFirst().orElseThrow();
            }
            catch (IOException failure) {
                return -1024;
            }
        }

        private static double percentile(List<Long> values, int p) {
            return values.get((values.size() * p - 1) / 100) / 1e6;
        }
    }

    static List<Input> read(Path path) throws IOException {
        return Files.readAllLines(path).stream().map(Input::parse).toList();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || Integer.parseInt(args[2]) <= 0) {
            throw new IllegalArgumentException("Expected models-directory fixtures-directory positive-seconds");
        }
        Path models = Path.of(args[0]);
        Path fixtures = Path.of(args[1]);
        long duration = TimeUnit.SECONDS.toNanos(Integer.parseInt(args[2]));
        try (var pt = new PtBrDetector(models.resolve("pii-br"));
                var en = new EnglishDetector(models.resolve("pii-en"));
                var pool = Executors.newFixedThreadPool(2)) {
            var portuguese = new Lane("pt", read(fixtures.resolve("pt.txt")), DetectionProfile.BALANCED.detector(pt));
            var english = new Lane("en", read(fixtures.resolve("en.txt")), DetectionProfile.BALANCED.detector(en));
            portuguese.warmUp();
            english.warmUp();
            System.out.println("language,elapsed_s,window_s,size,attempts,chat_ok,stream_ok,review_denied,"
                    + "attempt_p50_ms,attempt_p95_ms,attempt_p99_ms,heap_mib,rss_mib,live_threads,gc_ms,cpu_s");
            var tasks = new ExecutorCompletionService<Void>(pool);
            long start = System.nanoTime();
            try {
                tasks.submit(() -> portuguese.run(start, duration), null);
                tasks.submit(() -> english.run(start, duration), null);
                tasks.take().get();
                tasks.take().get();
            }
            finally {
                pool.shutdownNow();
            }
            if (pt.activeInferences() + en.activeInferences() + pt.pendingInferences() + en.pendingInferences() != 0) {
                throw new IllegalStateException("Inference did not drain");
            }
            System.err.println("Both lanes finished and drained");
        }
    }
}

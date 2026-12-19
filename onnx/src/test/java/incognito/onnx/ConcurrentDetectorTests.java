package incognito.onnx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import incognito.Detector.Hit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConcurrentDetectorTests {

    @Test
    void rejectsInvalidLimitsBeforeReadingModelFiles() {
        var directory = Path.of("missing-model");
        assertThatThrownBy(() -> new PtBrDetector(directory, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EnglishDetector(directory, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseMatchesSequentialInferenceWithConcurrentCallers() throws Exception {
        var directory = Path.of(System.getProperty("incognito.ptbr.directory"));
        verify("portuguese", () -> new PtBrDetector(directory), () -> new PtBrDetector(directory, 2));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishMatchesSequentialInferenceWithConcurrentCallers() throws Exception {
        var directory = Path.of(System.getProperty("incognito.en.directory"));
        verify("english", () -> new EnglishDetector(directory), () -> new EnglishDetector(directory, 2));
    }

    private static void verify(String language, Supplier<WordPieceDetector> sequential,
            Supplier<WordPieceDetector> concurrent) throws Exception {
        var rows = Corpus.load(Path.of("src/test/resources/red-team-v2"), List.of(language));
        List<List<Hit>> expected;
        try (var baseline = sequential.get()) {
            expected = rows.stream().map(row -> baseline.detect(row.text())).toList();
        }
        assertThat(expected).anyMatch(hits -> !hits.isEmpty());
        var detector = concurrent.get();
        try (detector; var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            pool.submit(() -> {
                Thread.currentThread().interrupt();
                assertThatThrownBy(() -> detector.detect(rows.getFirst().text())).isInstanceOf(IllegalStateException.class);
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
            }).get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> detector.detect("a ".repeat(511))).isInstanceOf(IllegalArgumentException.class);
            var start = new CyclicBarrier(4);
            var tasks = new ArrayList<Future<Void>>();
            for (int worker = 0; worker < start.getParties(); worker++) {
                int offset = worker;
                tasks.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    for (int i = 0; i < rows.size(); i++) {
                        int index = (i + offset) % rows.size();
                        var row = rows.get(index);
                        assertThat(detector.detect(row.text())).as("detections %s", row).isEqualTo(expected.get(index));
                    }
                    return null;
                }));
            }
            for (var task : tasks) {
                task.get(30, TimeUnit.SECONDS);
            }
            var finish = new CyclicBarrier(5);
            tasks.clear();
            for (int i = 0; i < 4; i++) {
                int index = i;
                tasks.add(pool.submit(() -> {
                    finish.await(10, TimeUnit.SECONDS);
                    try {
                        assertThat(detector.detect(rows.get(index).text())).isEqualTo(expected.get(index));
                    }
                    catch (IllegalStateException closed) {
                        assertThat(closed).hasMessage("Detector closed");
                    }
                    return null;
                }));
            }
            finish.await(10, TimeUnit.SECONDS);
            detector.close();
            for (var task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        }
        detector.close();
        assertThatThrownBy(() -> detector.detect(rows.getFirst().text())).isInstanceOf(IllegalStateException.class);
    }
}

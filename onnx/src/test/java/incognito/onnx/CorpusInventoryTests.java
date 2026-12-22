package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorpusInventoryTests {

    private static final Path ROOT = Path.of("src/test/resources");
    private static final Set<String> THREADS = Set.of("challenge-v2", "conversations", "conversation-holdout",
            "english-conversations", "turns", "long-turns");
    private static final Pattern SPACES = Pattern.compile("(?U)\\s+");

    @Test
    void checksForReusedMessagesAndTemplatesAcrossFiles() throws IOException {
        var inventory = new Inventory();
        var files = LongTurnTests.files(ROOT);
        assertThat(files).isNotEmpty();
        for (var file : files) {
            var path = ROOT.relativize(file);
            int line = 0;
            for (String annotated : Files.readAllLines(file)) {
                inventory.add(example(path, ++line, annotated));
            }
            assertThat(line).as("%s rows", path).isPositive();
        }
        for (var row : Corpus.load(IntakeTests.ROOT, IntakeTests.LANGUAGES)) {
            inventory.add(row);
        }
        for (var row : Corpus.load(Path.of("evaluation/cross-language"), CrossLanguageEvaluation.INPUTS)) {
            inventory.add(row);
        }
        for (var row : SpanishEvaluationTests.rows()) {
            inventory.add(row);
        }
        for (var row : FieldSampleTests.rows()) {
            inventory.add(row);
        }
        for (var sample : PrintedSample.values()) {
            for (var row : Corpus.loadBracketed(sample.root, PrintedSample.LANGUAGES)) {
                inventory.add(row);
            }
        }
        var operations = List.of("english", "check");
        for (var row : Corpus.load(Path.of("evaluation/scans/operations"), operations)) {
            inventory.add(row);
        }
        var ocrBatches = List.of(OcrSampleTests.BATCH, OcrHoldoutTests.BATCH);
        for (var batch : ocrBatches) {
            for (var row : batch.rows()) {
                inventory.add(row);
            }
        }
        System.out.printf("corpus files=%d rows=%d controls=%d spans=%d uniqueRows=%d templates=%d%n",
                files.size() + operations.size() + IntakeTests.LANGUAGES.size() + CrossLanguageEvaluation.INPUTS.size()
                        + ocrBatches.size() * OcrBatch.LANGUAGES.size() + 1 + FieldSampleTests.DATASETS.size()
                        + PrintedSample.values().length * PrintedSample.LANGUAGES.size(),
                inventory.rows, inventory.controls, inventory.spans,
                inventory.texts.size(), inventory.templates.size());
    }

    @Test
    void englishOperationalInputsRemainFrozen() throws Exception {
        var root = Path.of("evaluation/scans/operations");
        assertThat(OcrBatch.sha256(root.resolve("english.txt")))
                .isEqualTo("e954c8790bfb92939e3f2c967a686ea4876658ae3264f497b1f26d89190a4b48");
        assertThat(OcrBatch.sha256(root.resolve("check.txt")))
                .isEqualTo("ea1e1448bd5be7549f815beaabce50a46f3512b9a1d484f612bb3a4ae4f41510");
    }

    @Test
    void catchesRelabelingAndValueSubstitutionWithoutPrintingExamples() {
        var inventory = new Inventory();
        inventory.add(Corpus.parse("dev", 1, "Olá ⟦PERSON:Ana⟧"));
        var relabeled = Corpus.parse("reserve", 2, "OLA\u0301\u00A0 ⟦DOCUMENT:ANA⟧");
        assertThatThrownBy(() -> inventory.add(relabeled))
                .isInstanceOf(AssertionError.class).hasMessageContaining("message in dev:1 and reserve:2")
                .hasMessageNotContaining("ANA");
        var substituted = Corpus.parse("reserve", 3, "Olá ⟦PERSON:Lívia⟧");
        assertThatThrownBy(() -> inventory.add(substituted))
                .isInstanceOf(AssertionError.class).hasMessageContaining("template in dev:1 and reserve:3")
                .hasMessageNotContaining("Lívia");
        var sameFile = Corpus.parse("dev", 4, "Olá ⟦PERSON:Leandro⟧");
        assertThatThrownBy(() -> inventory.add(sameFile))
                .isInstanceOf(AssertionError.class).hasMessageContaining("template in dev:1 and dev:4");
        inventory.add(Corpus.parse("conversations/example", 1, "Call ⟦PERSON:Jo⟧"));
        inventory.add(Corpus.parse("conversations/example", 2, "Call ⟦PERSON:Lee⟧"));
    }

    private static Corpus.Example example(Path path, int line, String annotated) {
        String dataset = path.toString();
        return switch (path.getName(0).toString()) {
            case "english-conversations" -> EnglishConversationTests.unboundExample(dataset, line, annotated);
            case "conversations" -> Corpus.parse(dataset, line,
                    ConversationEvaluationTests.OWNER.matcher(annotated).replaceAll("⟦$1:"));
            case "turns", "long-turns" -> Corpus.parse(dataset, line,
                    IdentityTurnsTests.OWNER.matcher(annotated).replaceAll("⟦$1:"));
            default -> Corpus.parse(dataset, line, annotated);
        };
    }

    private static final class Inventory {
        final Map<String, Corpus.Example> texts = new HashMap<>();
        final Map<String, Corpus.Example> templates = new HashMap<>();
        int rows;
        int controls;
        int spans;

        void add(Corpus.Example row) {
            check(texts, "message", row.text(), row);
            var template = new StringBuilder();
            int cursor = 0;
            for (var hit : row.expected()) {
                template.append(row.text(), cursor, hit.start()).append("⟦⟧");
                cursor = hit.end();
            }
            template.append(row.text(), cursor, row.text().length());
            check(templates, "template", template.toString(), row);
            rows++;
            if (row.expected().isEmpty()) {
                controls++;
            }
            spans += row.expected().size();
        }

        private static void check(Map<String, Corpus.Example> seen, String kind, String text, Corpus.Example row) {
            String normalized = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
            String key = SPACES.matcher(normalized).replaceAll(" ").strip();
            var prior = seen.putIfAbsent(key, row);
            // Repetition within a thread can be intentional, e.g. corrections of the same field.
            if (prior != null) {
                boolean sameThread = prior.dataset().equals(row.dataset())
                        && THREADS.contains(Path.of(row.dataset()).getName(0).toString());
                assertThat(sameThread).as("Repeated %s in %s and %s", kind, prior, row).isTrue();
            }
        }
    }
}

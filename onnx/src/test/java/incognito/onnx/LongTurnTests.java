package incognito.onnx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class LongTurnTests {

    private static final Path THREADS = Path.of("src/test/resources/long-turns");
    private static final Path AUDIT = Path.of("src/test/resources/long-audit");

    @Test
    void freezesIndependentThreadsAndStandaloneMessages() throws Exception {
        var unique = new HashSet<String>();
        freeze(THREADS, "e0f136e69183fb797a9016a9b7d020af5f4fde4a6a8addeb61bff517084367aa", unique);
        freeze(AUDIT, "119b7d885a245c1db9422ad18468d4085a4bb0a210eff7aee90b146da65fbf81", unique);
        assertThat(unique).hasSize(300);
    }

    private static void freeze(Path root, String expected, Set<String> unique) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (var file : files(root)) {
            var name = root.relativize(file).toString().replace('\\', '/');
            digest.update((name + "\n").getBytes(StandardCharsets.UTF_8));
            digest.update(Files.readAllBytes(file));
            var rows = rows(file);
            assertThat(rows).hasSize(root.equals(AUDIT) ? 30 : 40);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(root.equals(AUDIT) ? 10 : 6);
            ChallengeTests.validateRows(rows, unique);
        }
        assertThat(HexFormat.of().formatHex(digest.digest())).isEqualTo(expected);
    }

    static List<Path> files(Path root) throws IOException {
        try (var files = Files.walk(root)) {
            return files.filter(file -> file.toString().endsWith(".txt")).sorted().toList();
        }
    }

    static List<Corpus.Example> rows(Path file) throws IOException {
        var rows = new ArrayList<Corpus.Example>();
        for (var line : Files.readAllLines(file)) {
            var text = IdentityTurnsTests.OWNER.matcher(line).replaceAll("⟦$1:");
            rows.add(Corpus.parse(file.getFileName().toString(), rows.size() + 1, text));
        }
        return rows;
    }

    @Test
    void rulesWithAndWithoutTrustedBindings() throws IOException {
        evaluate("pt", DetectionProfile.PERFORMANCE, null, 96, 10, new Limits(20, 0, 0));
        evaluate("en", DetectionProfile.PERFORMANCE, null, 91, 12, new Limits(20, 0, 0));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseWithLocalInference() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            evaluate("pt", DetectionProfile.BALANCED, model, 130, 10, new Limits(29, 0, 0));
            evaluate("pt", DetectionProfile.STRICT, model, 130, 10, new Limits(29, 1, 1));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishWithLocalInference() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            evaluate("en", DetectionProfile.BALANCED, model, 135, 11, new Limits(30, 3, 3));
            evaluate("en", DetectionProfile.STRICT, model, 134, 10, new Limits(30, 5, 4));
        }
    }

    private record Limits(int minimumExact, int maximumUnmatched, int maximumAlarms) {
        void check(Corpus.Scores scores, int total, int minimumCoverage) {
            assertThat(scores.expected).isEqualTo(total);
            assertThat(scores.full).isGreaterThanOrEqualTo(minimumCoverage);
            assertThat(scores.exact).isGreaterThanOrEqualTo(minimumExact);
            assertThat(scores.predicted - scores.exact).isLessThanOrEqualTo(maximumUnmatched);
            assertThat(scores.falseAlarms).isLessThanOrEqualTo(maximumAlarms);
            assertThat(scores.partial).isZero();
        }
    }

    private static void evaluate(String language, DetectionProfile profile, Detector model, int minimumExact,
            int minimumPending, Limits auditLimits) throws IOException {
        var detector = profile.detector(model);
        boolean pt = language.equals("pt");
        boolean rules = profile == DetectionProfile.PERFORMANCE;
        int total = pt ? 130 : 136;
        int unmatched = pt || rules ? 0 : 8 + (total - minimumExact);
        var files = files(THREADS.resolve(language));
        assertThat(files).hasSize(3);
        var unbound = new Corpus.Scores();
        var bound = new Corpus.Scores();
        int pending = 0;
        for (var file : files) {
            try (var chat = new Conversation(40, 1024)) {
                for (var row : rows(file)) {
                    score(chat, detector, row, unbound);
                    assertThat(chat.snapshot().edges()).as("ownership %s", row).isEmpty();
                    assertThat(chat.snapshot().mentions()).as("candidates %s", row).isEmpty();
                }
            }
            try (var chat = new Conversation(40, 1024)) {
                IdentityTurnsTests.replay(file, chat, detector, true, bound, 40, 6);
                assertThat(chat.history()).hasSize(34);
                pending += chat.snapshot().mentions().size();
            }
        }
        System.out.printf("long %s %s unbound %s%n", language, profile, unbound);
        System.out.printf("long %s %s bound %s pending=%d%n", language, profile, bound, pending);
        var limits = new Limits(minimumExact, unmatched, 0);
        limits.check(unbound, total, rules ? minimumExact : total);
        var bindingLimits = rules ? new Limits(total, 0, 0) : limits;
        bindingLimits.check(bound, total, total);
        assertThat(pending).isBetween(minimumPending, pt ? 10 : 12);
        var audit = new Corpus.Scores();
        for (var row : rows(AUDIT.resolve(pt ? "portuguese.txt" : "english.txt"))) {
            try (var chat = new Conversation()) {
                score(chat, detector, row, audit);
            }
        }
        System.out.printf("long-audit %s %s %s%n", language, profile, audit);
        auditLimits.check(audit, pt ? 29 : 30, auditLimits.minimumExact());
    }

    private static void score(Conversation chat, Detector detector, Corpus.Example row, Corpus.Scores scores) {
        scores.add(row, ChallengeTests.protect(chat, detector, row), Boolean.getBoolean("incognito.trace"));
    }
}

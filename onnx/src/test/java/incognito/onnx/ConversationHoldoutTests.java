package incognito.onnx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Detector.Hit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationHoldoutTests {

    private static final Path ROOT = Path.of("src/test/resources/conversation-holdout");
    private static final String HASH = "0fa881b2f0501ed0fcea5fc32db5413599c637f5368d5159a30a8931ed2a8d47";
    private static final List<String> THREADS = List.of(
            "appointment", "coworking", "electricity", "grant", "pickup", "returns");

    private static List<Corpus.Example> frozenRows() throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var paths = Files.list(ROOT)) {
            var files = paths.filter(path -> path.toString().endsWith(".txt")).sorted().toList();
            assertThat(files).containsExactlyElementsOf(THREADS.stream().map(name -> ROOT.resolve(name + ".txt")).toList());
            for (var file : files) {
                digest.update(Files.readAllBytes(file));
            }
        }
        assertThat(HexFormat.of().formatHex(digest.digest())).isEqualTo(HASH);
        return Corpus.load(ROOT, THREADS);
    }

    @Test
    void verifiesLockedThreadsBeforeInference() throws Exception {
        var rows = frozenRows();
        assertThat(rows).hasSize(48);
        assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum()).isEqualTo(68);
        for (var thread : THREADS) {
            var turns = rows.stream().filter(row -> row.dataset().equals(thread)).toList();
            assertThat(turns).hasSize(8);
            assertThat(turns.stream().filter(row -> row.expected().isEmpty())).hasSize(2);
        }
    }

    @Test
    void separatesRefusalFromExposureAndOvermasking() {
        var results = new Results();
        var row = Corpus.parse("example", 1, "⟦PERSON:Ada⟧ x");
        var negative = Corpus.parse("example", 2, "Hi");
        results.refuse(row);
        results.refuse(negative);
        results.accept(row, List.of(new Hit("PERSON", 4, 5)));
        results.accept(row, List.of(new Hit("PERSON", 1, 3)));
        results.accept(row, List.of(new Hit("OTHER", 0, 4)));
        results.accept(row, row.expected());
        results.accept(negative, List.of(new Hit("PERSON", 0, 2)));
        assertThat(results.refusedPositive).isOne();
        assertThat(results.refusedNegative).isOne();
        assertThat(results.blockedSpans).isOne();
        assertThat(results.accepted.expected).isEqualTo(4);
        assertThat(results.accepted.exact).isOne();
        assertThat(results.accepted.full).isEqualTo(2);
        assertThat(results.accepted.partial).isOne();
        assertThat(results.accepted.falseAlarms).isOne();
        assertThat(results.flaggedControls()).isEqualTo("1/2");
        assertThat(results.accepted.leakedExamples).isEqualTo(2);
        assertThat(results.fullyExposed).isOne();
        assertThat(results.fullWithExcess).isOne();
        assertThat(results.fullWithoutExcess).isOne();
        assertThat(results.accepted.excessUnits).isEqualTo(4);
        assertThat(results.falsePositiveTurns).isEqualTo(4);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.holdout", matches = "true")
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void comparesFreshAndRetainedStateOnTheSameInputs() throws Exception {
        var threads = frozenRows().stream().collect(Collectors.groupingBy(Corpus.Example::dataset));
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                var detector = profile.detector(model);
                for (var retain : List.of(false, true)) {
                    var results = new Results();
                    THREADS.forEach(thread -> evaluateThread(threads.get(thread), detector, results, retain));
                    results.report(profile, retain);
                }
            }
        }
    }

    private static void evaluateThread(List<Corpus.Example> rows, Detector detector, Results results, boolean retain) {
        if (retain) {
            try (var conversation = new Conversation()) {
                rows.forEach(row -> evaluate(conversation, detector, row, results));
            }
            return;
        }
        for (var row : rows) {
            try (var conversation = new Conversation()) {
                evaluate(conversation, detector, row, results);
            }
        }
    }

    private static void evaluate(Conversation conversation, Detector detector, Corpus.Example row, Results results) {
        var before = conversation.history();
        String output;
        try (var turn = conversation.begin()) {
            output = turn.protect(row.text(), detector, List.of());
            turn.commit();
        }
        catch (Conversation.NoDetectionsException refused) {
            assertThat(conversation.history().equals(before)).as("rollback %s", row).isTrue();
            results.refuse(row);
            return;
        }
        assertThat(conversation.history().size()).isEqualTo(before.size() + 1);
        results.accept(row, ConversationEvaluationTests.reconstruct(conversation, row, output));
    }

    private static final class Results {

        final Corpus.Scores accepted = new Corpus.Scores();
        int refusedPositive;
        int refusedNegative;
        int blockedSpans;
        int fullyExposed;
        int fullWithExcess;
        int fullWithoutExcess;
        int falsePositiveTurns;

        void refuse(Corpus.Example row) {
            if (row.expected().isEmpty()) {
                refusedNegative++;
            }
            else {
                refusedPositive++;
                blockedSpans += row.expected().size();
            }
        }

        void accept(Corpus.Example row, List<Hit> hits) {
            int previousExact = accepted.exact;
            var mask = accepted.add(row, hits, Boolean.getBoolean("incognito.trace"));
            if (accepted.exact - previousExact < hits.size()) {
                falsePositiveTurns++;
            }
            if (mask.labeledUnits() == 0) {
                return;
            }
            if (mask.exposedUnits() == mask.labeledUnits()) {
                fullyExposed++;
            }
            if (mask.exposedUnits() == 0) {
                if (mask.excessUnits() == 0) {
                    fullWithoutExcess++;
                }
                else {
                    fullWithExcess++;
                }
            }
        }

        String flaggedControls() {
            return accepted.falseAlarms + "/" + (accepted.controls + refusedNegative);
        }

        void report(DetectionProfile profile, boolean retain) {
            int gold = accepted.expected + blockedSpans;
            assertThat(gold).isEqualTo(68);
            assertThat(refusedPositive + accepted.leakedExamples + fullWithExcess + fullWithoutExcess).isEqualTo(36);
            assertThat(refusedNegative + accepted.controls).isEqualTo(12);
            assertThat(accepted.falseAlarms).isEqualTo(accepted.controls);
            assertThat(refusedPositive).isZero();
            assertThat(accepted.full).as("%s full coverage, retained=%s", profile, retain)
                    .isEqualTo(gold);
            var limits = profile == DetectionProfile.STRICT
                    ? new ScoreLimits(64, 9, 5, 75)
                    : new ScoreLimits(67, 2, 1, retain ? 11 : 6);
            limits.verify(profile + " retained=" + retain, accepted);
            System.out.printf(Locale.ROOT,
                    "%s retained=%s acceptedOnly={%s} endToEndFN=%d endToEndF1=%.1f blockedSpans=%d "
                            + "refusedPositive=%d refusedNegative=%d endToEndFalseAlarms=%s fullyExposed=%d "
                            + "fullWithExcess=%d fullWithoutExcess=%d falsePositiveTurns=%d%n",
                    profile, retain, accepted, gold - accepted.exact, 200.0 * accepted.exact / (gold + accepted.predicted),
                    blockedSpans, refusedPositive, refusedNegative, flaggedControls(), fullyExposed, fullWithExcess,
                    fullWithoutExcess, falsePositiveTurns);
        }
    }
}

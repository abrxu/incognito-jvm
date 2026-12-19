package incognito.onnx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Detector.Hit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeTests {

    private static final Path ROOT = Path.of("src/test/resources/challenge-v2");
    private static final Path EVASIONS = Path.of("src/test/resources/red-team-v2");
    private static final Path ACCEPTANCE = Path.of("src/test/resources/acceptance-v2");
    private static final Path AUDIT = Path.of("src/test/resources/audit-v2");
    private static final Path ROLES = Path.of("src/test/resources/roles");
    private static final String ROLES_HASH = "44eed1a189a758d30f3c42b9a882d0565c026ed5626ce68211de70b26643a795";
    private static final Path SEMANTICS = Path.of("src/test/resources/semantics");
    private static final String SEMANTICS_HASH = "7c80d5ffbc2ae3881de30fe20352710364ac50468aa103e46915460745e06cb3";
    private static final String AUDIT_HASH = "67fcfd9d0ace10596d526e557835017ca42e3af313f33acf59c9e52ac256022c";
    private static final String ACCEPTANCE_HASH = "e60600ca67fb00188282f766657b74ae958894c0ad74f6974c9516a683e4ce1c";
    private static final String EVASION_HASH = "f848a2e31c5fc272195b7bdef8a6e93912c9b07a394181a6e227dceb882149e4";
    private static final String HASH = "e02e436656a67bf874bedf0f6032051acafc5288f9ca3b3bf185ef50f10e84e8";
    private static final Set<String> TYPES = Set.of("PERSON", "ADDRESS", "CEP", "SSN", "RG", "CPF", "CNPJ",
            "DOCUMENT", "PASSPORT", "EMAIL", "DATE_OF_BIRTH", "PHONE", "IBAN", "DRIVER_LICENSE", "CREDIT_CARD", "IP_ADDRESS");

    private static List<String> threads(String path) throws IOException {
        try (var files = Files.list(ROOT.resolve(path))) {
            var names = files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".txt"))
                    .map(name -> path + "/" + name.substring(0, name.length() - 4)).sorted().toList();
            assertThat(names).hasSize(6);
            return names;
        }
    }

    @Test
    void freezesIndependentConversationsAndStandaloneMessages() throws Exception {
        var unique = new HashSet<String>();
        freezeConversations(unique);
        freeze(EVASIONS, EVASION_HASH, 28, 6, 30, 32, unique);
        freeze(ACCEPTANCE, ACCEPTANCE_HASH, 32, 8, 36, 36, unique);
        freeze(AUDIT, AUDIT_HASH, 24, 6, 27, 27, unique);
        freeze(SEMANTICS, SEMANTICS_HASH, 24, 8, 23, 23, unique);
        freeze(ROLES, ROLES_HASH, 12, 3, 30, 25, unique);
        assertThat(unique.size()).isEqualTo(432);
    }

    private static void freezeConversations(Set<String> unique) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (String path : List.of("en/probe", "en/reserve", "pt/probe", "pt/reserve")) {
            for (String name : threads(path)) {
                digest.update((name + "\n").getBytes(StandardCharsets.UTF_8));
                digest.update(Files.readAllBytes(ROOT.resolve(name + ".txt")));
                var rows = Corpus.load(ROOT, List.of(name));
                assertThat(rows).hasSize(8);
                assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(2);
                validateRows(rows, unique);
            }
        }
        assertThat(HexFormat.of().formatHex(digest.digest())).isEqualTo(HASH);
    }

    private static void freeze(Path folder, String hash, int count, int controls, int english, int portuguese,
            Set<String> unique) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (String language : List.of("english", "portuguese")) {
            digest.update(Files.readAllBytes(folder.resolve(language + ".txt")));
            var rows = Corpus.load(folder, List.of(language));
            assertThat(rows).hasSize(count);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(controls);
            assertThat(rows.stream().mapToInt(row -> row.expected().size()).sum())
                    .isEqualTo(language.equals("english") ? english : portuguese);
            validateRows(rows, unique);
        }
        assertThat(HexFormat.of().formatHex(digest.digest())).isEqualTo(hash);
    }

    static void validateRows(List<Corpus.Example> rows, Set<String> unique) {
        for (var row : rows) {
            assertThat(unique.add(row.text().strip())).as("unique %s", row).isTrue();
            assertThat(row.text().isBlank()).isFalse();
            for (var hit : row.expected()) {
                assertThat(hit.type()).as("known type %s", row).isIn(TYPES);
                String value = row.text().substring(hit.start(), hit.end());
                assertThat(value.isBlank() || !value.equals(value.strip())).as("boundaries %s", row).isFalse();
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void brazilianPortuguese() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            evaluate("pt/probe", model, new Limits(36, 0, 0), new Limits(36, 3, 25));
            challenge(SEMANTICS, "portuguese", model, new Limits(23, 0, 0), new Limits(23, 0, 0));
            challenge(EVASIONS, "portuguese", model, new Limits(29, 2, 26), new Limits(28, 4, 66));
            if (Boolean.getBoolean("incognito.holdout")) {
                evaluate("pt/reserve", model, new Limits(35, 0, 6), new Limits(35, 2, 57));
                challenge(ACCEPTANCE, "portuguese", model, new Limits(35, 0, 0), new Limits(33, 5, 65));
                challenge(AUDIT, "portuguese", model, new Limits(24, 0, 0), new Limits(23, 1, 14));
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void english() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            evaluate("en/probe", model, new Limits(69, 0, 0), new Limits(67, 0, 17));
            challenge(SEMANTICS, "english", model, new Limits(23, 0, 0), new Limits(23, 0, 30));
            challenge(EVASIONS, "english", model, new Limits(25, 0, 4), new Limits(24, 2, 31));
            if (Boolean.getBoolean("incognito.holdout")) {
                evaluate("en/reserve", model, new Limits(61, 0, 0), new Limits(55, 0, 48));
                challenge(ACCEPTANCE, "english", model, new Limits(35, 2, 14), new Limits(35, 4, 49));
                challenge(AUDIT, "english", model, new Limits(26, 0, 0), new Limits(26, 1, 10));
            }
        }
    }

    private static void challenge(Path folder, String language, Detector model,
            Limits balanced, Limits strict) throws IOException {
        var rows = Corpus.load(folder, List.of(language));
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            var results = new Results();
            var detector = profile.detector(model);
            for (var row : rows) {
                try (var conversation = new Conversation()) {
                    results.record(row, protect(conversation, detector, row));
                }
            }
            results.report(folder.getFileName() + "/" + language, profile, profile == DetectionProfile.STRICT ? strict : balanced);
        }
    }

    private static void evaluate(String path, Detector model, Limits balanced, Limits strict) throws IOException {
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            var results = new Results();
            var detector = profile.detector(model);
            for (var thread : threads(path)) {
                try (var conversation = new Conversation()) {
                    for (var row : Corpus.load(ROOT, List.of(thread))) {
                        results.record(row, protect(conversation, detector, row));
                    }
                }
            }
            results.report(path, profile, profile == DetectionProfile.STRICT ? strict : balanced);
        }
    }

    static List<Hit> protect(Conversation conversation, Detector detector, Corpus.Example row) {
        var before = conversation.history();
        String output;
        try (var turn = conversation.begin()) {
            output = turn.protect(row.text(), detector, List.of());
            turn.commit();
        }
        catch (Conversation.NoDetectionsException refused) {
            assertThat(conversation.history().equals(before)).as("rollback %s", row).isTrue();
            return List.of();
        }
        assertThat(conversation.history()).hasSize(before.size() + 1);
        return ConversationEvaluationTests.reconstruct(conversation, row, output);
    }

    private record Limits(int minimumExact, int maximumFalseAlarms, int maximumExcess) {}

    private static final class Results {
        final Corpus.Scores scores = new Corpus.Scores();
        int phones;
        int exactPhones;
        int emptyPositive;
        int exposed;
        int excess;

        void report(String path, DetectionProfile profile, Limits limits) {
            System.out.printf("challenge %s %s %s emptyPositive=%d exposedUnits=%d excessUnits=%d exactPhones=%d/%d%n",
                    path, profile, scores, emptyPositive, exposed, excess, exactPhones, phones);
            String suite = path + " " + profile;
            assertThat(scores.full).as("%s coverage", suite).isEqualTo(scores.expected);
            assertThat(exposed).as("%s uncovered units", suite).isZero();
            assertThat(emptyPositive).as("%s undetected messages", suite).isZero();
            assertThat(scores.exact).as("%s exact", suite).isGreaterThanOrEqualTo(limits.minimumExact());
            assertThat(scores.falseAlarms).as("%s controls", suite).isLessThanOrEqualTo(limits.maximumFalseAlarms());
            assertThat(excess).as("%s excess", suite).isLessThanOrEqualTo(limits.maximumExcess());
        }

        void record(Corpus.Example row, List<Hit> hits) {
            boolean trace = Boolean.getBoolean("incognito.trace");
            scores.add(row, hits, trace);
            for (var expected : row.expected()) {
                if (expected.type().equals("PHONE")) {
                    phones++;
                    if (hits.contains(expected)) {
                        exactPhones++;
                    }
                }
            }
            if (hits.isEmpty() && !row.expected().isEmpty()) {
                emptyPositive++;
            }
            var expected = mask(row.expected());
            var actual = mask(hits);
            var outside = (BitSet) actual.clone();
            outside.andNot(expected);
            expected.andNot(actual);
            exposed += expected.cardinality();
            excess += outside.cardinality();
            if (trace && (!expected.isEmpty() || !outside.isEmpty())) {
                System.out.printf("%s uncovered=%s extra=%s hits=%s%n", row, expected, outside, hits);
            }
        }

        private static BitSet mask(List<Hit> hits) {
            var bits = new BitSet();
            hits.forEach(hit -> bits.set(hit.start(), hit.end()));
            return bits;
        }
    }
}

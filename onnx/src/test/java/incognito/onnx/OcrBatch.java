package incognito.onnx;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import incognito.DetectionProfile;
import incognito.Detector;

import static org.assertj.core.api.Assertions.assertThat;

/** Use the same input checks and scoring for the development sample and the independent batch. */
record OcrBatch(String name, int size, int controls, Map<String, Map<String, Integer>> spans) {
    static final List<String> LANGUAGES = List.of("portuguese", "english");
    private static final Set<String> FROZEN_FILES = Set.of("portuguese.txt", "english.txt", "portuguese.md",
            "english.md", "review.md");
    private static final Set<String> TYPES = Set.of("PERSON", "EMAIL", "PHONE", "ADDRESS", "DATE_OF_BIRTH",
            "DOCUMENT", "CPF", "CNPJ", "CEP", "SSN", "CREDIT_CARD", "IBAN", "IP_ADDRESS");
    private static final Pattern SPACES = Pattern.compile("(?U)\\s+");

    private Path root() {
        return Path.of("evaluation", name);
    }

    List<Corpus.Example> rows() throws IOException {
        return Corpus.loadBracketed(root(), LANGUAGES);
    }

    void verifyFrozenFilesAndCounts() throws IOException, NoSuchAlgorithmException {
        var sums = Files.readAllLines(root().resolve("SHA256SUMS"));
        var listed = new HashSet<String>();
        for (String sum : sums) {
            var parts = sum.split("  ", 2);
            assertThat(parts).hasSize(2);
            assertThat(FROZEN_FILES).contains(parts[1]);
            listed.add(parts[1]);
            assertThat(sha256(root().resolve(parts[1]))).as(parts[1]).isEqualTo(parts[0]);
        }
        assertThat(listed).hasSameSizeAs(sums).isEqualTo(FROZEN_FILES);
        for (String language : LANGUAGES) {
            var bytes = Files.readAllBytes(root().resolve(language + ".txt"));
            assertThat(bytes).isNotEmpty();
            assertThat(bytes[bytes.length - 1]).isEqualTo((byte) '\n');
            assertThat(new String(bytes, StandardCharsets.UTF_8)).doesNotContain("\r", "\uFEFF", "\n\n");
        }
        var seen = new HashSet<String>();
        for (var row : rows()) {
            for (var span : row.expected()) {
                assertThat(TYPES).as("%s type", row).contains(span.type());
            }
            String key = SPACES.matcher(Normalizer.normalize(row.text(), Normalizer.Form.NFC)
                    .toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
            assertThat(seen.add(key)).as("%s repeats a message", row).isTrue();
        }
        for (String language : LANGUAGES) {
            var rows = Corpus.loadBracketed(root(), List.of(language));
            assertThat(rows).as(language).hasSize(size);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty()).count())
                    .as(language).isEqualTo((long) controls);
            var counts = new TreeMap<String, Integer>();
            rows.forEach(row -> row.expected().forEach(span -> counts.merge(span.type(), 1, Integer::sum)));
            assertThat(counts).as(language).isEqualTo(new TreeMap<>(spans.get(language)));
        }
    }

    void reportInputs() throws IOException, NoSuchAlgorithmException {
        if (!Boolean.getBoolean("incognito.ocr.report")) {
            return;
        }
        System.out.printf("%s revision=%s java=%s%n", name, System.getProperty("incognito.revision", "unrecorded"),
                System.getProperty("java.runtime.version"));
        for (String file : FROZEN_FILES) {
            System.out.printf("%s input %s sha256=%s%n", name, file, sha256(root().resolve(file)));
        }
        reportWeights("portuguese", "incognito.ptbr.directory", "model_int8.onnx");
        reportWeights("english", "incognito.en.directory", "model_quantized.onnx");
    }

    private void reportWeights(String language, String property, String weights)
            throws IOException, NoSuchAlgorithmException {
        String directory = System.getProperty(property);
        if (directory == null || directory.isBlank()) {
            System.out.printf("%s %s model profiles skipped, set %s%n", name, language, property);
            return;
        }
        System.out.printf("%s %s weights=%s sha256=%s%n", name, language, weights, sha256(Path.of(directory, weights)));
    }

    private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    void check(String language, DetectionProfile profile, Detector model, int expected,
            int minCovered, int maxExposed, ScoreLimits limits) throws IOException {
        var scores = measure(language, profile, model, expected);
        limits.verify(language + " " + profile, scores);
        assertThat(scores.full).as("%s %s covered", language, profile).isGreaterThanOrEqualTo(minCovered);
        assertThat(scores.exposedUnits).as("%s %s exposed", language, profile).isLessThanOrEqualTo(maxExposed);
    }

    Corpus.Scores measure(String language, DetectionProfile profile, Detector model, int expected) throws IOException {
        var rows = Corpus.loadBracketed(root(), List.of(language));
        var detector = profile.detector(model);
        var scores = new Corpus.Scores();
        int incompleteWithHits = 0;
        for (var row : rows) {
            var hits = detector.detect(row.text());
            var mask = scores.add(row, hits, Boolean.getBoolean("incognito.trace"));
            if (Boolean.getBoolean("incognito.ocr.pairs")) {
                System.out.printf("%s pair %s %s %d covered=%s exposed=%d excess=%d%n", name, language, profile,
                        row.line(), row.expected().stream().map(hit -> mask.fullyCovered().contains(hit) ? "1" : "0")
                                .collect(Collectors.joining()), mask.exposedUnits(), mask.excessUnits());
            }
            if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                incompleteWithHits++;
            }
        }
        System.out.printf("%s %s %s rows=%d %s incompleteWithHits=%d%n", name, language, profile, rows.size(), scores,
                incompleteWithHits);
        scores.byType.forEach((type, result) ->
                System.out.printf("%s %s %s %s %s%n", name, language, profile, type, result));
        assertThat(scores.controls).isEqualTo(controls);
        assertThat(scores.expected).isEqualTo(expected);
        return scores;
    }
}

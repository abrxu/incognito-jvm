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

import incognito.DetectionProfile;
import incognito.Detector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OcrSampleTests {
    static final Path ROOT = Path.of("evaluation/ocr");
    static final List<String> LANGUAGES = List.of("portuguese", "english");
    private static final Set<String> FROZEN_FILES = Set.of("portuguese.txt", "english.txt", "portuguese.md",
            "english.md", "review.md");
    private static final Set<String> TYPES = Set.of("PERSON", "EMAIL", "PHONE", "ADDRESS", "DATE_OF_BIRTH",
            "DOCUMENT", "CPF", "CNPJ", "CEP", "SSN", "CREDIT_CARD", "IBAN", "IP_ADDRESS");
    private static final Pattern SPACES = Pattern.compile("(?U)\\s+");

    private static final Map<String, Map<String, Integer>> SPANS = Map.of(
            "portuguese", Map.of("PERSON", 17, "EMAIL", 5, "PHONE", 8, "ADDRESS", 6, "DATE_OF_BIRTH", 6,
                    "DOCUMENT", 5, "CPF", 5, "CNPJ", 3, "CEP", 5),
            "english", Map.of("PERSON", 9, "EMAIL", 5, "PHONE", 7, "ADDRESS", 7, "DATE_OF_BIRTH", 6,
                    "DOCUMENT", 6, "SSN", 4));
    private static final Map<String, Integer> CONTROLS = Map.of("portuguese", 14, "english", 14);

    static List<Corpus.Example> rows() throws IOException {
        return Corpus.loadBracketed(ROOT, LANGUAGES);
    }

    @Test
    void parsesCorruptedValuesInline() {
        var row = Corpus.parseBracketed("ocr", 1, "N0ME: [PERSON|Jo se Qu1ntao] CPFdo titular:[CPF|l23.456 .789-O1]");
        assertThat(row.text()).isEqualTo("N0ME: Jo se Qu1ntao CPFdo titular:l23.456 .789-O1");
        assertThat(row.expected()).containsExactly(new Detector.Hit("PERSON", 6, 19),
                new Detector.Hit("CPF", 34, 49));
        var piped = Corpus.parseBracketed("ocr", 2, "Cod [DOCUMENT|A|123|B]");
        assertThat(piped.text()).isEqualTo("Cod A|123|B");
        assertThat(piped.expected()).containsExactly(new Detector.Hit("DOCUMENT", 4, 11));
        assertThat(Corpus.parseBracketed("ocr", 3, "Pedido 123.456.789-01 sem rótulo").expected()).isEmpty();
    }

    @Test
    void rejectsMalformedBracketedAnnotations() {
        for (String annotated : List.of("a [PERSON|] b", "a [PERSON| Ana] b", "a [PERSON|Ana ] b",
                "a [person|Ana] b", "a [PERSON|Ana b", "a PERSON|Ana] b", "a [PERSON|x [EMAIL|y]] b",
                "a [PERSON:Ana] b", "a ⟦PERSON:Ana⟧ b", "[PERSON|Ana] [", "   ")) {
            assertThatThrownBy(() -> Corpus.parseBracketed("ocr", 1, annotated))
                    .as(annotated).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void verifiesFrozenFilesAndCounts() throws Exception {
        var sums = Files.readAllLines(ROOT.resolve("SHA256SUMS"));
        var listed = new HashSet<String>();
        for (String sum : sums) {
            var parts = sum.split("  ", 2);
            assertThat(parts).hasSize(2);
            listed.add(parts[1]);
            assertThat(sha256(ROOT.resolve(parts[1]))).as(parts[1]).isEqualTo(parts[0]);
        }
        assertThat(listed).hasSameSizeAs(sums).isEqualTo(FROZEN_FILES);
        for (String language : LANGUAGES) {
            var bytes = Files.readAllBytes(ROOT.resolve(language + ".txt"));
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
            var rows = Corpus.loadBracketed(ROOT, List.of(language));
            assertThat(rows).as(language).hasSize(48);
            assertThat(rows.stream().filter(row -> row.expected().isEmpty()).count())
                    .as(language).isEqualTo(CONTROLS.get(language).longValue());
            var counts = new TreeMap<String, Integer>();
            rows.forEach(row -> row.expected().forEach(span -> counts.merge(span.type(), 1, Integer::sum)));
            assertThat(counts).as(language).isEqualTo(new TreeMap<>(SPANS.get(language)));
        }
    }

    @BeforeAll
    static void reportInputs() throws IOException, NoSuchAlgorithmException {
        if (!Boolean.getBoolean("incognito.ocr.report")) {
            return;
        }
        System.out.printf("ocr revision=%s java=%s%n", System.getProperty("incognito.revision", "unrecorded"),
                System.getProperty("java.runtime.version"));
        for (String file : FROZEN_FILES) {
            System.out.printf("ocr input %s sha256=%s%n", file, sha256(ROOT.resolve(file)));
        }
        reportWeights("portuguese", "incognito.ptbr.directory", "model_int8.onnx");
        reportWeights("english", "incognito.en.directory", "model_quantized.onnx");
    }

    private static void reportWeights(String language, String property, String weights)
            throws IOException, NoSuchAlgorithmException {
        String directory = System.getProperty(property);
        if (directory == null || directory.isBlank()) {
            System.out.printf("ocr %s model profiles skipped, set %s%n", language, property);
            return;
        }
        System.out.printf("ocr %s weights=%s sha256=%s%n", language, weights, sha256(Path.of(directory, weights)));
    }

    private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    @Test
    void rulesOnlyProfileKeepsLabeledFieldCoverage() throws IOException {
        check("portuguese", DetectionProfile.PERFORMANCE, null, 60, 32, 515, new ScoreLimits(32, 7, 3, 55));
        check("english", DetectionProfile.PERFORMANCE, null, 44, 23, 431, new ScoreLimits(23, 7, 4, 44));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseModelKeepsLabeledFieldCoverage() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            check("portuguese", DetectionProfile.BALANCED, model, 60, 54, 44, new ScoreLimits(47, 36, 7, 203));
            check("portuguese", DetectionProfile.STRICT, model, 60, 54, 37, new ScoreLimits(46, 49, 10, 535));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishModelKeepsLabeledFieldCoverage() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            check("english", DetectionProfile.BALANCED, model, 44, 36, 76, new ScoreLimits(29, 43, 9, 156));
            check("english", DetectionProfile.STRICT, model, 44, 36, 76, new ScoreLimits(24, 132, 11, 1269));
        }
    }

    private static void check(String language, DetectionProfile profile, Detector model, int expected,
            int minCovered, int maxExposed, ScoreLimits limits) throws IOException {
        var rows = Corpus.loadBracketed(ROOT, List.of(language));
        var detector = profile.detector(model);
        var scores = new Corpus.Scores();
        int incompleteWithHits = 0;
        for (var row : rows) {
            var hits = detector.detect(row.text());
            var mask = scores.add(row, hits, Boolean.getBoolean("incognito.trace"));
            limits = accountForCpuVariation(limits, row, profile, hits);
            if (!hits.isEmpty() && mask.exposedUnits() > 0) {
                incompleteWithHits++;
            }
        }
        System.out.printf("ocr %s %s rows=%d %s incompleteWithHits=%d%n", language, profile, rows.size(), scores,
                incompleteWithHits);
        scores.byType.forEach((type, result) ->
                System.out.printf("ocr %s %s %s %s%n", language, profile, type, result));
        assertThat(scores.controls).isEqualTo(14);
        assertThat(scores.expected).isEqualTo(expected);
        limits.verify(language + " " + profile, scores);
        assertThat(scores.full).as("%s %s covered", language, profile).isGreaterThanOrEqualTo(minCovered);
        assertThat(scores.exposedUnits).as("%s %s exposed", language, profile).isLessThanOrEqualTo(maxExposed);
    }

    @Test
    void allowsOnlyTheObservedProfileRowAndSpanForCpuDifferences() throws IOException {
        var limits = new ScoreLimits(12, 7, 2, 40);
        var pt = Corpus.loadBracketed(ROOT, List.of("portuguese"));
        var en = Corpus.loadBracketed(ROOT, List.of("english"));
        var address = List.of(new Detector.Hit("ADDRESS", 64, 80));
        var ssn = List.of(new Detector.Hit("SSN", 66, 71));
        assertThat(accountForCpuVariation(limits, pt.get(30), DetectionProfile.BALANCED, address))
                .isEqualTo(new ScoreLimits(12, 7, 2, 47));
        assertThat(accountForCpuVariation(limits, pt.get(30), DetectionProfile.STRICT, address)).isEqualTo(limits);
        assertThat(accountForCpuVariation(limits, pt.get(30), DetectionProfile.BALANCED,
                List.of(new Detector.Hit("ADDRESS", 63, 80)))).isEqualTo(limits);
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            assertThat(accountForCpuVariation(limits, en.get(6), profile, ssn))
                    .isEqualTo(new ScoreLimits(12, 8, 2, 45));
            assertThat(accountForCpuVariation(limits, en.get(5), profile, ssn)).isEqualTo(limits);
            assertThat(accountForCpuVariation(limits, pt.get(6), profile, ssn)).isEqualTo(limits);
            assertThat(accountForCpuVariation(limits, en.get(6), profile,
                    List.of(new Detector.Hit("SSN", 66, 72)))).isEqualTo(limits);
        }
        assertThat(accountForCpuVariation(limits, en.get(6), DetectionProfile.PERFORMANCE, ssn)).isEqualTo(limits);
    }

    // Keep raw scores intact. Allow only the observed extra public spans on the two frozen rows.
    private static ScoreLimits accountForCpuVariation(ScoreLimits limits, Corpus.Example row,
            DetectionProfile profile, List<Detector.Hit> hits) {
        if (profile == DetectionProfile.BALANCED && row.dataset().equals("portuguese") && row.line() == 31
                && hits.contains(new Detector.Hit("ADDRESS", 64, 80))) {
            // Arm64 starts at 71. The same control is flagged on both CPUs.
            return new ScoreLimits(limits.minimumExact(), limits.maximumUnmatched(),
                    limits.maximumFalseAlarms(), limits.maximumExcess() + 7);
        }
        if ((profile == DetectionProfile.BALANCED || profile == DetectionProfile.STRICT)
                && row.dataset().equals("english") && row.line() == 7
                && hits.contains(new Detector.Hit("SSN", 66, 71))) {
            return new ScoreLimits(limits.minimumExact(), limits.maximumUnmatched() + 1,
                    limits.maximumFalseAlarms(), limits.maximumExcess() + 5);
        }
        return limits;
    }
}

package incognito.onnx;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Detector.Hit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FirstNameTests {
    private static final Path ROOT = Path.of("src/test/resources/first-names");

    @ParameterizedTest
    @ValueSource(strings = {"pt-a", "pt-b", "pt-c", "pt-d", "pt-e",
            "en-a", "en-b", "en-c", "en-d", "en-e"})
    void checksPositiveAndControlLabels(String batch) throws IOException {
        var rows = Corpus.load(ROOT, List.of(batch));
        assertThat(rows).hasSize(100);
        assertThat(rows.stream().filter(row -> row.expected().isEmpty())).hasSize(50);
        for (var row : rows) {
            if (!row.expected().isEmpty()) {
                assertThat(row.expected()).singleElement().extracting(Hit::type).isEqualTo("PERSON");
            }
        }
    }

    @Test
    void requiresACompleteRepeatedWordAndModelEvidence() {
        float[] scores = {5, 2, 0, 0};
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor rosa.", 4, scores)).isTrue();
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor rosa.", 3, scores)).isFalse();
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor azul.", 4, scores)).isFalse();
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu o rosaí.", 4, scores)).isFalse();
        assertThat(PtBrDetector.isRepeatedName("Luz, você apagou a luz?", 3, scores)).isTrue();
        assertThat(PtBrDetector.isRepeatedName("Santos abriu uma mostra de santos.", 6, scores)).isFalse();
        scores[2] = 3;
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor rosa.", 4, scores)).isFalse();
    }

    @Test
    void preservesOtherSpansAndSkipsOverlaps() {
        String text = "My manager Will approved it. My friend May called me.";
        int start = text.indexOf("May");
        var first = new Hit("PERSON", 11, 15);
        var second = new Hit("PERSON", start, start + 3);
        assertThat(EnglishDetector.addRoleNames(text, List.of())).containsExactly(first, second);
        var prior = new Hit("SENSITIVE", 0, 15);
        assertThat(EnglishDetector.addRoleNames(text, List.of(prior))).containsExactly(prior, second);
        assertThat(EnglishDetector.addRoleNames(text, List.of(second))).containsExactly(first, second);
        assertThat(EnglishDetector.addRoleNames("Bill approved for payment.", List.of())).isEmpty();
        assertThat(EnglishDetector.addRoleNames("Your manager Will call tomorrow.", List.of())).isEmpty();
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void distinguishesNamesFromColorsAndPlaces() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            var detector = DetectionProfile.BALANCED.detector(model);
            assertThat(detector.detect("Rosa escolheu a cor rosa.")).containsExactly(new Hit("PERSON", 0, 4));
            assertThat(detector.detect("Rosa Lima escolheu a cor rosa.")).containsExactly(new Hit("PERSON", 0, 9));
            assertThat(detector.detect("Santos abriu uma exposição de imagens de santos de madeira.")).isEmpty();
            assertThat(detector.detect("Esmeralda abriu sua quinta franquia de joias de esmeralda.")).isEmpty();
            verify(detector, "pt-a", new ScoreLimits(47, 5, 3, 30));
            verify(detector, "pt-b", new ScoreLimits(42, 1, 0, 15));
            verify(detector, "pt-c", new ScoreLimits(46, 1, 1, 5));
            verify(detector, "pt-d", new ScoreLimits(38, 2, 2, 13));
            verify(detector, "pt-e", new ScoreLimits(36, 1, 1, 7));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesNamesFromModalVerbs() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            var detector = DetectionProfile.BALANCED.detector(model);
            assertThat(detector.detect("My manager Will approved it.")).containsExactly(new Hit("PERSON", 11, 15));
            assertThat(detector.detect("My manager will approve it.")).isEmpty();
            verify(detector, "en-a", new ScoreLimits(50, 23, 22, 116));
            verify(detector, "en-b", new ScoreLimits(48, 13, 12, 86));
            verify(detector, "en-c", new ScoreLimits(46, 2, 2, 9));
            verify(detector, "en-d", new ScoreLimits(50, 0, 0, 0));
            verify(detector, "en-e", new ScoreLimits(50, 3, 3, 20));
        }
    }

    private static void verify(Detector detector, String batch, ScoreLimits limits) throws IOException {
        var scores = new Corpus.Scores();
        for (var row : Corpus.load(ROOT, List.of(batch))) {
            scores.add(row, detector.detect(row.text()), false);
        }
        System.out.printf("first-names %s balanced %s%n", batch, scores);
        limits.verify(batch, scores);
    }
}

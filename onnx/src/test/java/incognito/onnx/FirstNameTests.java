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
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor rOSA.", 4, scores)).isFalse();
        assertThat(PtBrDetector.isRepeatedName("Luz, você apagou a luz?", 3, scores)).isTrue();
        assertThat(PtBrDetector.isRepeatedName("Santos abriu uma mostra de santos.", 6, scores)).isFalse();
        scores[2] = 3;
        assertThat(PtBrDetector.isRepeatedName("Rosa escolheu a cor rosa.", 4, scores)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"escolheu", "preferiu", "selecionou"})
    void checksTheFirstStandaloneRepetitionAfterAColorChoice(String verb) {
        float[] scores = {5, 2, 0};
        String subject = "Rosa " + verb;
        assertThat(PtBrDetector.isRepeatedName(subject + " a cor rosa para pintar a rosa.", 4, scores)).isTrue();
        assertThat(PtBrDetector.isRepeatedName(subject + " a cor rosa-claro para a rosa.", 4, scores)).isFalse();
        assertThat(PtBrDetector.isRepeatedName(subject + " uma rosa da cor rosa.", 4, scores)).isFalse();
    }

    @Test
    void usesTheWholeWordWhenTokenizedIntoSeveralPieces() {
        String text = "Amparo encontrou no coral o amparo de que precisava.";
        var pieces = new CasedWordPiece(List.of("Am", "##paro", "[UNK]")).encode(text);
        assertThat(pieces).startsWith(new CasedWordPiece.Piece(0, 0, 6), new CasedWordPiece.Piece(1, 0, 6));
        assertThat(PtBrDetector.isRepeatedName(text, pieces.getFirst().end(), new float[]{3, 2, 0})).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Your manager Will need access tomorrow.",
            "Your doctor May need more information.",
            "My manager Will proceed with it.",
            "Our Assistant Manager approved the return.",
            "My Driver License expired yesterday.",
            "My Manager Name was updated.",
            "I told my manager Monday was a public holiday."
    })
    void skipsModalsTitlesAndDays(String text) {
        assertThat(EnglishDetector.addRoleNames(text, List.of())).isEmpty();
    }

    @Test
    void ignoresOnlyAnIsolatedPersonPredictionForAnAudioConnectorLabel() {
        String text = "Select the setting labelled Audio Jack.";
        int start = text.indexOf("Jack");
        var jack = new Hit("PERSON", start, start + 4);
        assertThat(EnglishDetector.isAudioConnectorLabel(text, List.of(jack))).isTrue();
        assertThat(EnglishDetector.isAudioConnectorLabel(text, List.of(new Hit("ADDRESS", start, start + 4))))
                .isFalse();
        assertThat(EnglishDetector.isAudioConnectorLabel(text, List.of(new Hit("PERSON", start - 6, start + 4))))
                .isFalse();
        assertThat(EnglishDetector.isAudioConnectorLabel(text + " Ask Jack.", List.of(jack,
                new Hit("PERSON", text.length() + 5, text.length() + 9)))).isFalse();
        for (String message : List.of("My technician Jack called.", "Select the option labeled Jack.",
                "Select the option labeled Audio Jack's settings.", "The button labeled Audio Jack-Smith broke.")) {
            int name = message.indexOf("Jack");
            assertThat(EnglishDetector.isAudioConnectorLabel(message, List.of(new Hit("PERSON", name, name + 4))))
                    .as(message).isFalse();
        }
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
            assertThat(detector.detect("Rosa escolheu a cor rosa para pintar a rosa."))
                    .containsExactly(new Hit("PERSON", 0, 4));
            assertThat(detector.detect("Rosa Lima escolheu a cor rosa.")).containsExactly(new Hit("PERSON", 0, 9));
            assertThat(detector.detect("Santos abriu uma exposição de imagens de santos de madeira.")).isEmpty();
            assertThat(detector.detect("Esmeralda abriu sua quinta franquia de joias de esmeralda.")).isEmpty();
            assertThat(detector.detect("Vitória escolheu seu novo prefeito após uma vitória apertada.")).isEmpty();
            assertThat(detector.detect("Santos escolheu uma coleção de santos de madeira para a exposição.")).isEmpty();
            assertThat(detector.detect("Socorro abriu o primeiro pronto-socorro do município.")).isEmpty();
            verify(detector, "pt-a", new ScoreLimits(47, 5, 3, 30), 47, 21);
            verify(detector, "pt-b", new ScoreLimits(42, 1, 0, 15), 43, 35);
            verify(detector, "pt-c", new ScoreLimits(46, 1, 1, 5), 46, 21);
            verify(detector, "pt-d", new ScoreLimits(38, 2, 2, 13), 38, 66);
            verify(detector, "pt-e", new ScoreLimits(36, 1, 1, 7), 36, 66);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesNamesFromModalVerbs() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            var detector = DetectionProfile.BALANCED.detector(model);
            assertThat(detector.detect("My manager Will approved it.")).containsExactly(new Hit("PERSON", 11, 15));
            assertThat(detector.detect("My manager will approve it.")).isEmpty();
            assertThat(detector.detect("My manager Will approved it. The request failed with status 403."))
                    .containsExactly(new Hit("PERSON", 11, 15));
            assertThat(detector.detect("My coworker Bill said the queue has 123 jobs."))
                    .containsExactly(new Hit("PERSON", 12, 16));
            assertThat(detector.detect("The option labeled Headphone Jack disappeared from my sound menu after the update."))
                    .isEmpty();
            assertThat(detector.detect("My technician Jack called.")).containsExactly(new Hit("PERSON", 14, 18));
            verify(detector, "en-a", new ScoreLimits(50, 23, 22, 116), 50, 0);
            verify(detector, "en-b", new ScoreLimits(48, 13, 12, 86), 49, 3);
            verify(detector, "en-c", new ScoreLimits(46, 2, 2, 9), 46, 14);
            verify(detector, "en-d", new ScoreLimits(50, 0, 0, 0), 50, 0);
            verify(detector, "en-e", new ScoreLimits(50, 3, 3, 20), 50, 0);
        }
    }

    private static void verify(Detector detector, String batch, ScoreLimits limits,
            int minCovered, int maxExposed) throws IOException {
        var scores = new Corpus.Scores();
        for (var row : Corpus.load(ROOT, List.of(batch))) {
            scores.add(row, detector.detect(row.text()), false);
        }
        System.out.printf("first-names %s balanced %s%n", batch, scores);
        limits.verify(batch, scores);
        assertThat(scores.full).as(batch).isGreaterThanOrEqualTo(minCovered);
        assertThat(scores.exposedUnits).as(batch).isLessThanOrEqualTo(maxExposed);
    }
}

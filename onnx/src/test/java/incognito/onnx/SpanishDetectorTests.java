package incognito.onnx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Detector.Hit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpanishDetectorTests {

    @Test
    void rejectsAnUnknownVocabularyBeforeLoadingNativeCode(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("vocab.txt"), "unexpected");
        assertThatThrownBy(() -> new SpanishDetector(directory)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsOnlyPeopleFromTheNineModelLabels() {
        var pieces = new CasedWordPiece(List.of("Ayer", "Elena", "Ríos", "Acme", "Lima"))
                .encode("Ayer Elena Ríos Acme Lima");
        var logits = new float[7][9];
        logits[1][8] = logits[2][3] = logits[3][7] = logits[4][2] = logits[5][0] = 1;
        assertThat(SpanishDetector.people(pieces, logits)).containsExactly(new Hit("PERSON", 5, 15));
        logits[4][5] = Float.NaN;
        assertThatThrownBy(() -> SpanishDetector.people(pieces, logits)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Tag("spanish-model")
    @EnabledIfSystemProperty(named = "incognito.es.directory", matches = ".+")
    void addsPeopleAlongsideSpanishRulesWhileKeepingPublicText() {
        var model = new SpanishDetector(Path.of(System.getProperty("incognito.es.directory")));
        try (model) {
            var detector = Detector.combine(DetectionProfile.BALANCED.detector(model), Detector.spanish());
            String text = "Ayer hablé con Elena García en Madrid. DNI: 00000000T";
            assertThat(detector.detect(text)).containsExactly(
                    new Hit("PERSON", text.indexOf("Elena"), text.indexOf(" en Madrid")),
                    new Hit("DOCUMENT", text.indexOf("00000000T"), text.length()));
            assertThat(model.detect("El museo de Madrid abre mañana.")).isEmpty();
            assertThat(model.detect("correo: turno@example.org")).containsExactly(new Hit("EMAIL", 8, 25));
        }
        assertThatThrownBy(() -> model.detect("hola")).isInstanceOf(IllegalStateException.class);
    }
}

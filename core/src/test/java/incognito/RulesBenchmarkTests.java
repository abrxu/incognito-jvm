package incognito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RulesBenchmarkTests {
    @Test
    void keepsPortugueseThenEnglishInTheMixedDirectory(@TempDir Path mixed) throws IOException {
        Files.write(mixed.resolve("pt.txt"), Collections.nCopies(21, "Sou ⟦PERSON:Lívia⟧."));
        Files.write(mixed.resolve("en.txt"), Collections.nCopies(21, "Call ⟦PHONE:312-555-0134⟧."));
        var inputs = RulesBenchmark.inputs(mixed);
        assertThat(inputs).hasSize(42);
        assertThat(inputs.subList(0, 21)).containsOnly("Sou Lívia.");
        assertThat(inputs.subList(21, 42)).containsOnly("Call 312-555-0134.");
    }

    @Test
    void stripsSpanishLabelsAndPreservesControls(@TempDir Path directory) throws IOException {
        var file = directory.resolve("spanish.txt");
        Files.writeString(file, "Soy [PERSON|Ámbar]. | Nací el [DATE_OF_BIRTH|3 de mayo].\n"
                + "La cuota es de $ 38.500,00.\n".repeat(95));
        var inputs = RulesBenchmark.inputs(file);
        assertThat(inputs).hasSize(96);
        assertThat(inputs.getFirst()).isEqualTo("Soy Ámbar. | Nací el 3 de mayo.");
        assertThat(inputs.subList(1, 96)).containsOnly("La cuota es de $ 38.500,00.");
    }

    @Test
    void rejectsIncompleteOrMalformedFixtures(@TempDir Path directory) throws IOException {
        var file = directory.resolve("spanish.txt");
        Files.writeString(file, "Un mensaje.\n");
        assertThatThrownBy(() -> RulesBenchmark.inputs(file)).isInstanceOf(IllegalArgumentException.class);
        Files.write(file, Collections.nCopies(96, "[PERSON|Ámbar"));
        assertThatThrownBy(() -> RulesBenchmark.inputs(file)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void selectsEachRuleSet() {
        var text = "DNI: 00000000Z. Correo: desk@example.org. IP: 192.0.2.41";
        assertThat(RulesBenchmark.detector("baseline").detect(text)).extracting(Detector.Hit::type)
                .containsExactly("EMAIL");
        assertThat(RulesBenchmark.detector("performance").detect(text)).extracting(Detector.Hit::type)
                .containsExactly("EMAIL", "IP_ADDRESS");
        assertThat(RulesBenchmark.detector("spanish").detect(text)).extracting(Detector.Hit::type)
                .containsExactly("DOCUMENT");
        assertThat(RulesBenchmark.detector("performance+spanish").detect(text)).extracting(Detector.Hit::type)
                .containsExactly("DOCUMENT", "EMAIL", "IP_ADDRESS");
    }

    @Test
    void rejectsUnknownProfilesAndNonpositiveCycles() {
        assertThatThrownBy(() -> RulesBenchmark.detector("unknown")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RulesBenchmark.main(new String[]{"mixed", "performance", "0"}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

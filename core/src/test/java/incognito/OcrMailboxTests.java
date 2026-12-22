package incognito;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class OcrMailboxTests {

    @ParameterizedTest
    @CsvSource({
            "'Volunteer email: ', rowan_k7@lantern test",
            "'Reply to ', proof-42@records org",
            "'📄 Enviar para ', pasta+férias@navio com.br",
            "'Email address: ', records+copymailroom.org",
            "'Email address is ', records+copymailroom.org",
            "'Envio por e-mail para ', guia+reciboservico.net",
            "'Retorno pelo endereço eletrônico ', retorno+guiaexample.org",
            "'Correio eletronico: ', equipe_5oficina.com.br",
            "'✉️ E-mail: ', sócio+novo\u200bcaixa.org"
    })
    void protectsTheWholeObservationAndRestoresOnlyWithTheSamePermission(String prefix, String value) {
        String text = prefix + value + ".";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                    new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.text()).isEqualTo(prefix + result.tokens().getFirst() + ".");
                assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", value))).isEqualTo(text);
                var unrelated = scope.referencesFor("EMAIL", "other@example.org");
                assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(result.text(), unrelated));
            }
        }
    }

    @Test
    void leavesQuotesOutsideTheValue() {
        for (String value : List.of("team@host test", "equipe+fichacaixa.org")) {
            String text = "Email: '" + value + "'.";
            assertThat(DetectionProfile.PERFORMANCE.detector(null).detect(text)).containsExactly(
                    new Detector.Hit("EMAIL", 8, 8 + value.length()));
        }
    }

    @ParameterizedTest
    @CsvSource({"team+test@example.tech, test", "guia@navio.online, com", "proof@records.example, org"})
    void neverExtendsACompleteAddressJustBecauseTheNextWordLooksLikeASuffix(String value, String word) {
        String text = "Email: " + value + " " + word + ".";
        for (var profile : DetectionProfile.values()) {
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, profile.detector(ignored -> List.of()));
                assertThat(result.text()).isEqualTo("Email: " + result.tokens().getFirst() + " " + word + ".");
                assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", value))).isEqualTo(text);
            }
        }
    }

    @Test
    void keepsOrdinaryMailboxesSeparateFromLabelsAndPublicWords() {
        for (String suffix : List.of(" test.", " org.", " com.", " com prazo hoje.", " e versão 2.")) {
            String text = "📄 Email: team+test@example.org" + suffix;
            for (var profile : DetectionProfile.values()) {
                var detector = profile.detector(ignored -> List.of());
                assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                        new Detector.Hit("EMAIL", text.indexOf("team"), text.length() - suffix.length()));
            }
        }
    }

    @Test
    void ignoresAmbiguousHostsFilenamesCommandsAndIncompleteValues() {
        for (String text : List.of(
                "E-mail: example.org", "E-mail: https://equipe_5.example.org", "Site: arquivo+inbox.org",
                "E-mail: public_guide.org?view=all", "https://user@host test.", "ssh build@staging test",
                "https://files.test/?email=public_guide.org", "https://files.test/path/email=public_guide.org",
                "https://files.test/?contact-email=public_guide.org", "cmd --email=public_docs.org",
                "E-mail: user@host test.md", "Email: https://user@host test.",
                "E-mail: mail.service.org", "Email address: public_guide.pdf", "E-mail: list+files.org/index",
                "E-mail: equipe+nome", "Lista: equipe_5oficina.com.br", "anexe a+ficha.org",
                "Ask @team test.", "Use o@terminal com cuidado.", "help@desk today.", "guide@portal org.pdf",
                "File: pin@stage test-25", "E-mail: help+docs.org.zip", "org @ caixa test")) {
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text).isEmpty();
            }
        }
    }
}

package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SpanishSpokenEmailTests {

    @Test
    void protectsOnlyTheDictatedMailboxWhenSpanishIsEnabled() {
        String prefix = "📨 Correo electrónico: ";
        String value = "luna [arroba] biblioteca [punto] org";
        String text = prefix + value + ", por favor.";
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(profile.detect(text)).isEmpty();
        assertThat(Detector.combine(profile, Detector.spanish()).detect(text))
                .containsExactly(new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
    }

    @Test
    void includesSpokenDotsOnBothSidesOfArroba() {
        for (String value : List.of("ana punto sol arroba ejemplo punto org",
                "lu\u0301z PUNTO ríos ARROBA núbe PUNTO com PUNTO mx",
                "d’ávila+alta(arroba)correo{punto}ejemplo[punto]edu[punto]ar")) {
            String prefix = "Escríbeme a «";
            String text = prefix + value + "» mañana.";
            assertThat(Detector.spanish().detect(text)).as(text)
                    .containsExactly(new Detector.Hit("EMAIL", prefix.length(), prefix.length() + value.length()));
        }
    }

    @Test
    void leavesProseFilesAndIncompleteAddressesAlone() {
        for (String text : List.of("Está a punto de salir.", "Venta por arroba de punto fino.",
                "Una arroba de punto es suficiente.", "Falta una arroba o punto final.",
                "El archivo es notas punto pdf", "notas arroba ejemplo punto pdf",
                "luna arroba ejemplo punto org.pdf", "luna arroba ejemplo punto",
                "Correo electrónico arroba ejemplo punto org", "Correo: [arroba] ejemplo punto org",
                "Correo: - arroba ejemplo punto org", "Correo: luna arroba - punto org",
                "Correo: luna arroba punto org", "Correo: luna arroba ejemplo\npunto org",
                "Está a punto de@ejemplo.org", "Correo: luna@ejemplo.org")) {
            assertThat(Detector.spanish().detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void acceptsMixedSeparatorsWithoutExtendingAnOrdinaryAddressIntoProse() {
        for (String value : List.of("ana punto sol arroba ejemplo.org", "luna@ejemplo punto org",
                "ana punto sol@ejemplo.org", "luna arroba ejemplo punto com.ar")) {
            assertThat(Detector.spanish().detect(value)).as(value)
                    .containsExactly(new Detector.Hit("EMAIL", 0, value.length()));
        }
        String ordinary = "luna@ejemplo.org";
        String text = ordinary + " punto final.";
        assertThat(Detector.spanish().detect(text)).isEmpty();
        assertThat(Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish()).detect(text))
                .containsExactly(new Detector.Hit("EMAIL", 0, ordinary.length()));
    }

    @Test
    void keepsTheWholeDictationUnderOneEmailPermissionBesideASeparatePhone() {
        var detector = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        String value = "luna+alta arroba eje\u200bmplo punto org";
        String text = "Correo: " + value + " | Móvil: 600 00 00 00";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, detector);
            assertThat(result.tokens()).hasSize(2);
            String email = result.tokens().getFirst();
            String phone = result.tokens().getLast();
            assertThat(email).startsWith("<EMAIL:");
            assertThat(phone).startsWith("<PHONE:");
            assertThat(result.text()).isEqualTo("Correo: " + email + " | Móvil: " + phone);
            assertThat(scope.restore(email, Set.of(email))).isEqualTo(value);
            assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(email, Set.of(phone)));
        }
    }

    @Test
    void defersTheSpanishPhoneRuleButKeepsAnIndependentProfileConflictSensitive() {
        String text = "Tel: 0000000000+alta arroba ejemplo punto org";
        int start = text.indexOf('0');
        var profile = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(Detector.spanish().detect(text)).containsExactly(new Detector.Hit("EMAIL", start, text.length()));
        assertThat(profile.detect(text)).containsExactly(new Detector.Hit("PHONE", start, start + 10));
        assertThat(Detector.combine(profile, Detector.spanish()).detect(text))
                .containsExactly(new Detector.Hit("SENSITIVE", start, text.length()));
    }
}

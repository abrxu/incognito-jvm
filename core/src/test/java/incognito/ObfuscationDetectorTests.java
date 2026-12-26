package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ObfuscationDetectorTests {
    private final Detector detector = new ObfuscationDetector();

    @Test
    void detectsSpelledAndMixedCaseNamesInBothLanguages() {
        assertMatches("Consulte J O A O e J O Ã O, por favor.", "PERSON", "J O A O", "J O Ã O");
        assertMatches("Call J O H N or J-o-h-n today.", "PERSON", "J O H N", "J-o-h-n");
        assertMatches("JoÃO, jOhN, then M a r i a.", "PERSON", "JoÃO", "jOhN", "M a r i a");
        assertMatches("Nome: Q u e n t i n, confirmado.", "PERSON", "Q u e n t i n");
        assertMatches("Patient: Z.e.p.h.y.r", "PERSON", "Z.e.p.h.y.r");
        assertMatches("J O A\u0303 O", "PERSON", "J O A\u0303 O");
        assertMatches("J O A O da S I L V A e J O H N Smith", "PERSON", "J O A O da S I L V A", "J O H N Smith");
        assertMatches("Maria S i l v a", "PERSON", "Maria S i l v a");
        assertMatches("Contato: 李\u200b明", "PERSON", "李\u200b明");
        assertMatches("Jo\u200bão Nascimento", "PERSON", "Jo\u200bão Nascimento");
        assertMatches("M A R I A J U L I A e J O H N", "PERSON", "M A R I A J U L I A", "J O H N");
        assertMatches("J O H N brown jacket", "PERSON", "J O H N");
    }

    @Test
    void protectsInvisibleAndFullwidthCharactersWithoutLosingOffsets() {
        String text = "🧪 Consulte Jo\u200bão, ＪＯＨＮ, 123.456.789-\u206000 e an\u200da@example.org.";
        assertThat(detector.detect(text)).containsExactly(
                hit(text, "PERSON", "Jo\u200bão"), hit(text, "PERSON", "ＪＯＨＮ"),
                hit(text, "CPF", "123.456.789-\u206000"), hit(text, "EMAIL", "an\u200da@example.org"));
        try (var scope = new Scope()) {
            var protectedText = scope.detectAndProtect(text, detector);
            assertThat(protectedText.text()).matches("🧪 Consulte <PERSON:[a-f0-9]{32}>, <PERSON:[a-f0-9]{32}>, "
                    + "<CPF:[a-f0-9]{32}> e <EMAIL:[a-f0-9]{32}>[.]");
            assertThat(scope.restore(protectedText.text(), Set.copyOf(protectedText.tokens()))).isEqualTo(text);
        }
    }

    @Test
    void recognizesSpacedDocumentFormsWithoutCrossingSubjectBoundaries() {
        assertMatches("CPF: 1 2 3 4 5 6 7 8 9 0 0, outro 123 456 789 00.", "CPF", "1 2 3 4 5 6 7 8 9 0 0", "123 456 789 00");
        assertMatches("SSN: 1-2-3-4-5-6-7-8-9; 123 - 45 - 6789", "SSN", "1-2-3-4-5-6-7-8-9", "123 - 45 - 6789");
        assertMatches("RG: 1 2 3 4 5 6 7 8 X", "RG", "1 2 3 4 5 6 7 8 X");
        assertMatches("CPF: １２３ ４５６ ７８９ ００", "CPF", "１２３ ４５６ ７８９ ００");
    }

    @Test
    void handlesTextualEmailSeparators() {
        assertMatches("Envie a ana [arroba] exemplo [ponto] org e ligue.", "EMAIL", "ana [arroba] exemplo [ponto] org");
        assertMatches("Reach john (at) example (dot) com today.", "EMAIL", "john (at) example (dot) com");
        assertMatches("Email: ana at example.com, then call.", "EMAIL", "ana at example.com");
        assertMatches("Use ana @ mail . example . org, thanks.", "EMAIL", "ana @ mail . example . org");
        assertMatches("john at example dot org", "EMAIL", "john at example dot org");
        assertMatches("ana [ARROBA] exemplo [ponto] org", "EMAIL", "ana [ARROBA] exemplo [ponto] org");
        assertMatches("jo (A\u200bT) example dot org", "EMAIL", "jo (A\u200bT) example dot org");
        assertMatches("john＠example．org", "EMAIL", "john＠example．org");
        assertMatches("Envie o aviso a erica@example.com. Dados adicionais: CPF.", "EMAIL", "erica@example.com");
        assertMatches("Reach john dot reed at example dot org.", "EMAIL", "john dot reed at example dot org");
        assertMatches("Use j o h n [at] example [dot] org.", "EMAIL", "j o h n [at] example [dot] org");
    }

    @Test
    void masksInternalApostrophesWithoutEatingSurroundingQuotes() {
        var input = "✉️ Reply to 'eva.o'neil+ops@example.org' or ‘d’água@example.net’.";
        var first = hit(input, "EMAIL", "eva.o'neil+ops@example.org");
        var second = hit(input, "EMAIL", "d’água@example.net");
        assertThat(Detector.baseline().detect(input)).containsExactly(first, second);
        assertThat(detector.detect(input)).containsExactly(first, second);
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(ignored -> List.of()).detect(input)).containsExactly(first, second);
        }
        assertMatches("E-mail: d’água [arroba] example [ponto] org.", "EMAIL", "d’água [arroba] example [ponto] org");
        assertMatches("E-mail: Ｄ＇Ávila＠example．org.", "EMAIL", "Ｄ＇Ávila＠example．org");
        assertMatches("Use ''d'angelo@example.org''.", "EMAIL", "d'angelo@example.org");
        assertThat(detector.detect("She's at example.org.")).isEmpty();
    }

    @Test
    void handlesAnUnbrokenRunOfApostrophesAndLettersBeforeTheAddress() {
        var prefix = "a'".repeat(32000) + "b ";
        var input = prefix + "eva.o'neil@example.org";
        assertThat(Detector.baseline().detect(input))
                .containsExactly(new Detector.Hit("EMAIL", prefix.length(), input.length()));
    }

    @Test
    void doesNotTreatUnrelatedWordsLettersOrNumbersAsObfuscation() {
        for (var text : List.of("A B C D", "H T T P", "R G B", "A-B-C-D", "vErSiOn", "normal\u200bword",
                "meet at example.com", "1 2 3 4 5 6 7 8 9 10 11", "item 123 and 456 / 78",
                "João and John", "João\nSilva", "J\nO\nA\nO", "Nome: Ana")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void allProfilesApplyTheRulesWithoutChangingTheBaseline() {
        String text = "J O Ã O; john (at) example (dot) org";
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(ignored -> List.of()).detect(text)).containsExactly(
                    hit(text, "PERSON", "J O Ã O"), hit(text, "EMAIL", "john (at) example (dot) org"));
        }
        assertThat(Detector.baseline().detect(text)).isEmpty();
    }

    private void assertMatches(String text, String type, String... values) {
        assertThat(detector.detect(text)).containsExactly(java.util.Arrays.stream(values)
                .map(value -> hit(text, type, value)).toArray(Detector.Hit[]::new));
    }

    private static Detector.Hit hit(String text, String type, String value) {
        int start = text.indexOf(value);
        return new Detector.Hit(type, start, start + value.length());
    }
}

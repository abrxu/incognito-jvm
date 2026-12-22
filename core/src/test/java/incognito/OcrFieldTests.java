package incognito;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class OcrFieldTests {

    static Stream<Arguments> fields() {
        return Stream.of(
                arguments("CPF", "📄 C P F: ", "OOO.123 .456-7l"),
                arguments("CPF", "CPFdo titular:", "O00123456I2"),
                arguments("CNPJ", "CNPJ da empresa: ", "AB.C12.O34/0001-l2"),
                arguments("CEP", "C E P~", "O0.00I-23O"),
                arguments("CEP", "CEP", "Ｏ０１２３‑４５６"),
                arguments("SSN", "SSN/TIN ", "9O1 - O1 - 23l4"),
                arguments("SSN", "Soc. Sec. No.: ", "OOO-l2-3O45"),
                arguments("PHONE", "Telefone: ", "+55 (OO) 9 5555-O1 12"),
                arguments("PHONE", "Cel. ", "(O0)95555-O1O2"),
                arguments("PHONE", "Phone No.: ", "(2O2) 555-O1l8"),
                arguments("PHONE", "Contact: ", "+1 2O2 555 O1l3"),
                arguments("PHONE", "Ph: ", "555-O1l2"),
                arguments("DATE_OF_BIRTH", "Data de nascimento: ", "O2/1O/199l"),
                arguments("DATE_OF_BIRTH", "Nasc.: ", "2l.1O.1989"),
                arguments("DATE_OF_BIRTH", "Date of B1rth (MM/DD/YYYY): ", "O 6/1l/1985"),
                arguments("DATE_OF_BIRTH", "Birthdate: ", "198O-1O-1B"),
                arguments("DATE_OF_BIRTH", "D.O.B. ", "199l-1O-28"));
    }

    @ParameterizedTest
    @MethodSource("fields")
    void coversTheValueAndRestoresTheScanVerbatim(String type, String label, String value) {
        String text = label + value + ".";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit(type, label.length(), label.length() + value.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.text()).isEqualTo(label + result.tokens().getFirst() + ".");
                assertThat(scope.restore(result.text(), Set.copyOf(result.tokens()))).isEqualTo(text);
            }
        }
    }

    @Test
    void keepsLookalikesUnrelatedFieldsAndIncompleteValuesVisible() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("Pacote OOO.123 .456-7l", "Peça O0.00I-23O", "Claim 9O1-O1-23l4",
                "CNPJ pendente. Lote AB.C12.O34/0001-l2", "Shipping date O2/1O/199l", "SKU (2O2) 555-O1l8",
                "SSN: OOO-OO-OOOO", "CPF: OOO.123.456-7l9", "CEP: O0.00I-23OA", "Phone: 555-O1l2X",
                "DOB: MM/DD/YYYY", "CEP pendente, lote O0.00I-23O", "REFCEP: O0.00I-23O",
                "SSN: OOO-IO-OI12 Room 324", "DOB: 198O-1O-1BETA", "CEP: O0.00I-23O_id")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void preservesEmailAuthorizationWhenTheMailboxLooksLikeANumber() {
        for (var email : List.of("555-O118@example.org", "555-O118+tag@example.org", "555-O118.test@example.org",
                "555-O118-test@example.org", "CEP12345-67O@example.org", "555-0100 @ example.org",
                "555-O118 [at] example.org", "555-O118 [arroba] exemplo [ponto] org", "555-O118@mail . example . org")) {
            String text = "Contact: " + email;
            for (var profile : DetectionProfile.values()) {
                try (var scope = new Scope()) {
                    var result = scope.detectAndProtect(text, profile.detector(ignored -> List.of()));
                    var allowed = scope.referencesFor("EMAIL", email);
                    assertThat(allowed).as("%s %s", profile, email).hasSize(1);
                    assertThat(scope.restore(result.text(), allowed)).isEqualTo(text);
                }
            }
        }
    }

    @Test
    void preservesEmailAuthorizationWhenTheMailboxLooksLikeABirthDate() {
        for (String email : List.of("1O.12.198O@example.org", "1980-12-10+tag@example.org",
                "1O.12.198O [at] example [dot] org")) {
            String text = "DOB: " + email + ".";
            for (var profile : DetectionProfile.values()) {
                var detector = profile.detector(ignored -> List.of());
                assertThat(detector.detect(text)).as("%s %s", profile, text)
                        .containsExactly(new Detector.Hit("EMAIL", 5, 5 + email.length()));
                try (var scope = new Scope()) {
                    var result = scope.detectAndProtect(text, detector);
                    assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", email))).isEqualTo(text);
                }
            }
        }
    }

    @Test
    void keepsPublicReferencesNextToARealPostalField() {
        String prefix = "Pedido nº CEP12345-67O | CEP: ";
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(rules.detect(prefix + "O0.00I-23O")).containsExactly(
                new Detector.Hit("CEP", prefix.length(), prefix.length() + 10));
        assertThat(rules.detect("Produto SKU CEP3O125-O70-B")).isEmpty();
    }

    @Test
    void onlyAllowsJoinedFieldsAfterAMatchedValueWithAnExplicitNextLabel() {
        var text = "Phone: 2O2-555-O118DOB: 09-1O-198OCPF: OOO.123.456-7lCEP: O0.00I-23O";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PHONE", 7, 19), new Detector.Hit("DATE_OF_BIRTH", 24, 34),
                    new Detector.Hit("CPF", 39, 53), new Detector.Hit("CEP", 58, 68));
        }
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(rules.detect("SKU1CEP: O0.00I-23O")).isEmpty();
        assertThat(rules.detect("Phone: 2O2-555-O118DOBX: 09-1O-198O")).isEmpty();
    }

    @Test
    void onlyPrefersThePostalCodeOverAContainedAddressFragment() {
        String text = "C E P~O0.00I-23O.";
        Detector fragment = ignored -> List.of(new Detector.Hit("ADDRESS", 13, 16));
        Detector crossing = ignored -> List.of(new Detector.Hit("ADDRESS", 13, 17));
        assertThat(DetectionProfile.BALANCED.detector(fragment).detect(text))
                .containsExactly(new Detector.Hit("CEP", 6, 16));
        assertThat(DetectionProfile.BALANCED.detector(crossing).detect(text))
                .containsExactly(new Detector.Hit("SENSITIVE", 6, 17));
    }

    @Test
    void keepsSeparateFieldsAndPrefersTheFullNumberOverAModelFragment() {
        String text = "SSN: 9O1-O1-23l4 | Tel: 2O2-555-O118";
        Detector fragment = ignored -> List.of(new Detector.Hit("DOCUMENT", 12, 16));
        assertThat(DetectionProfile.BALANCED.detector(fragment).detect(text)).containsExactly(
                new Detector.Hit("SSN", 5, 16), new Detector.Hit("PHONE", 24, 36));
    }
}

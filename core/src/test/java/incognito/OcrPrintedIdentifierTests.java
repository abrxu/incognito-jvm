package incognito;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class OcrPrintedIdentifierTests {

    static Stream<Arguments> printedFields() {
        return Stream.of(
                arguments("CPF", "📄 CPF do responsável financeiro: ", "OOO,123.456-7l"),
                arguments("CPF", "CPF do titular ", "000,123,456-78"),
                arguments("CPF", "C P F: ", "000.123, 456-78"),
                arguments("CPF", "CPF da responsavel financeira: ", "OOO.123.456-7l"),
                arguments("PHONE", "Call back on mobile ", "404/555-0158"),
                arguments("PHONE", "Work ph0ne: ", "4O4 / 555‑O158"),
                arguments("PHONE", "Cliente–Mobile: ", "4O4/555-O158"),
                arguments("PHONE", "No caller ID—Call back at ", "4O4-555-O158"),
                arguments("PHONE", "Area code—Phone: ", "4O4-555-O158"),
                arguments("PHONE", "No caller ID—Call back at ", "4O4/555-O158"),
                arguments("PHONE", "Area code—Phone: ", "4O4/555-O158"),
                arguments("SSN", "SSN (nine digits): ", "000450000"),
                arguments("SSN", "SSN (9 digits) ", "OOO-45-678l"),
                arguments("SSN", "Social Security Number (9 digits): ", "OOO45678l"));
    }

    @ParameterizedTest
    @MethodSource("printedFields")
    void protectsOnlyTheOriginalValue(String type, String label, String value) {
        String suffix = ", 9:30.";
        String text = label + value + suffix;
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                    new Detector.Hit(type, label.length(), label.length() + value.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.text()).isEqualTo(label + result.tokens().getFirst() + suffix);
                assertThat(scope.restore(result.text(), scope.referencesFor(type, value))).isEqualTo(text);
            }
        }
    }

    static Stream<Arguments> mailboxes() {
        return Stream.of(
                arguments("SSN (9 digits): ", "OOO45678l@example.org"),
                arguments("SSN (9 digits): OOO 45 ", "678l@example.org"),
                arguments("CPF: OOO,123,", "456-7l@example.org"),
                arguments("CPF do responsável financeiro: OOO.123. ", "456-7l@example.org"),
                arguments("Mobile: 4O4/", "555-O158@example.org"),
                arguments("Mobile: 4O4/", "555-O158 [at] example [dot] org"));
    }

    @ParameterizedTest
    @MethodSource("mailboxes")
    void preservesMailboxAuthorization(String label, String email) {
        String text = label + email;
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                    new Detector.Hit("EMAIL", label.length(), text.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(scope.restore(result.text(), scope.referencesFor("EMAIL", email))).isEqualTo(text);
            }
        }
    }

    @Test
    void keepsJoinedFieldsAndANeighboringEmailSeparate() {
        String cpf = "OOO,123.456-7l";
        String ssn = "OOO45678l";
        String phone = "4O4/555-O158";
        String email = "5@example.org";
        String text = "📄 CPF: " + cpf + "SSN (9 digits): " + ssn + "Mobile: " + phone + " " + email;
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("CPF", text.indexOf(cpf), text.indexOf(cpf) + cpf.length()),
                    new Detector.Hit("SSN", text.indexOf(ssn), text.indexOf(ssn) + ssn.length()),
                    new Detector.Hit("PHONE", text.indexOf(phone), text.indexOf(phone) + phone.length()),
                    new Detector.Hit("EMAIL", text.indexOf(email), text.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                var tokens = result.tokens();
                var allowed = scope.referencesFor("EMAIL", email);
                assertThat(scope.restore(tokens.getLast(), allowed)).isEqualTo(email);
                assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(result.text(), allowed));
            }
        }
    }

    @ParameterizedTest
    @MethodSource("printedFields")
    void keepsValuesGluedToAConfirmedMailboxLabel(String type, String label, String value) {
        String mailbox = "caixa+teste@example.org";
        for (String cue : List.of("E-mail: ", "EMAIL=", "-Email: ")) {
            String text = label + value + cue + mailbox;
            for (var profile : DetectionProfile.values()) {
                var detector = profile.detector(ignored -> List.of());
                assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                        new Detector.Hit(type, label.length(), label.length() + value.length()),
                        new Detector.Hit("EMAIL", text.length() - mailbox.length(), text.length()));
            }
        }
    }

    @Test
    void leavesListsReferencesAndIncompleteValuesVisible() {
        for (String text : List.of(
                "Reference 4O4/555-O158", "SKU-Mobile: 4O4/555-O158", "Mobile ID: 4O4/555-O158",
                "SKU–Mobile: 4O4/555-O158", "REF—Phone 4O4/555-O158", "Mobile: 4O4/555-O158Email: unavailable",
                "Phone: 4O4/555-O158-ABC", "CPF: OOO,123.456-7l-42", "SSN (9 digits): OOO45678l–ABC",
                "Mobile 4O4/555-O158/2", "Phone 4O4/555-O158.csv", "Phone 4O4/555-O1589",
                "Mobile 4O4/555-O15 9:30", "Phone 4O4/555-O15 9 months", "Phone 4O4/555-BOSS",
                "Order (9 digits): OOO45678l", "REF-SSN (9 digits): OOO45678l", "SSN (8 digits): OOO45678l",
                "SSN (9 digits): OOO45678l/3", "SSN (nine digits): OOO45678lA", "SSN (9 digits): OOO45678",
                "SSN (9 digits): OOO45678 9:30", "SSN (9 digits): OOO45678 9 months",
                "Lote 000,123,456-78", "REF-CPF: OOO,123,456-7l", "CPF 000, 123, 456, 78",
                "CPF: 000,123,456-7", "CPF: OOO,123,456-7lX", "CPF: OOO,123,456-7l/2",
                "CPF: 000,123,456-7 9:30", "CEP: OO,123-456")) {
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, text).isEmpty();
            }
        }
    }
}

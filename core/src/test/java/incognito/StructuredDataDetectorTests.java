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

class StructuredDataDetectorTests {

    private final Detector detector = new StructuredDataDetector();

    static Stream<Arguments> examples() {
        return Stream.of(
                arguments("ADDRESS", "🏡 Entregar em ", "Rua\u200B das Acácias, 2 1, Bento Gonçalves - RS, 00000-062"),
                arguments("ADDRESS", "Casa na ", "Avenida Ipiranga, nº 14"),
                arguments("ADDRESS", "Send to ", "6 6 Cypress Lane, Santa Fe, NM 00001"),
                arguments("ADDRESS", "Office at ", "123 River Street"),
                arguments("DATE_OF_BIRTH", "Nascida em ", "13 de março de 1991"),
                arguments("DATE_OF_BIRTH", "Born on ", "August 8, 1989"),
                arguments("DATE_OF_BIRTH", "DOB ", "0 3 / 2 0 / 1 9 9 2"),
                arguments("DATE_OF_BIRTH", "Nasceu em ", "1 9 9 3 - 0 2 - 0 4"),
                arguments("PASSPORT", "Passport number ", "XX-ABC-Z0001234"),
                arguments("PASSPORT", "Em “Passaporte”, informei ", "ZA000136"),
                arguments("PASSPORT", "Troquei o passaporte e agora o número é ", "ZZ000842"),
                arguments("DRIVER_LICENSE", "A CNH tem o numero de registro: ", "00000000938"),
                arguments("DRIVER_LICENSE", "Em 'CNH' preenchi ", "00000000361"),
                arguments("DOCUMENT", "Documento de teste ", "ID-XYZ-07400"),
                arguments("DOCUMENT", "State ID ", "D L - F A K E - 9 9 9 9 9"),
                arguments("DOCUMENT", "Documento ", "00000000"),
                arguments("DOCUMENT", "Ticket ", "AB-１２"),
                arguments("CNPJ", "CNPJ ", "ABCDEFGHIJKL00"),
                arguments("IBAN", "Destination ", "ZZ00ABCDEFGHIJK"),
                arguments("CEP", "CEP ", "１２３４５６７８"),
                arguments("RG", "RG ", "12345678-X"),
                arguments("IP_ADDRESS", "Host ", "feab::abcd"),
                arguments("PHONE", "Me liga em ", "+ 5 5 2 1 9 8 8 8 8 0 0 0 1"),
                arguments("PHONE", "Call ", "(5 0 8) 5 5 5 - 0 1 0 7"),
                arguments("PHONE", "My phone is ", "1-202-555-0198"),
                arguments("PHONE", "Phone: ", "1 (202) 555-0102"),
                arguments("PHONE", "Office ", "+1 (703) 555-0184"),
                arguments("RG", "RG ", "00 000 000 1"),
                arguments("SSN", "SSN: ", "666000001"),
                arguments("CREDIT_CARD", "Card ", "0000.0000.0000.0000"),
                arguments("CREDIT_CARD", "Cartão ", "4111 1111 1111 1111"));
    }

    @Test
    void documentFieldsDoNotConsumeDatesOtherLabelsOrUnrelatedNumbers() {
        for (var text : List.of("No campo “passaporte” digitei 2026-08-15.", "A CNH tem o número de protocolo 00000000123.",
                "O passaporte e agora o número do lote ZZ000136.", "Em 'passaporte' informei o RG ZZ000136.",
                "No campo “passaporte” digitei ZZ0001362.", "A CNH tem número de registro 00000000123A.",
                "O passaporte expirou. Agora o número é ZZ000136.")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    @ParameterizedTest
    @MethodSource("examples")
    void coversWholeFieldAndRestoresVerbatim(String type, String prefix, String value) {
        String text = prefix + value + ".";
        assertThat(detector.detect(text)).containsExactly(new Detector.Hit(type, prefix.length(), text.length() - 1));
        try (var scope = new Scope()) {
            var message = scope.detectAndProtect(text, detector);
            assertThat(scope.restore(message.text(), Set.copyOf(message.tokens()))).isEqualTo(text);
        }
    }

    @Test
    void keepsUnrelatedTextAndFieldBoundaries() {
        for (var text : List.of("Request HTTP 502 failed.", "See section ISO 9001.", "Chamado 12345678.", "Avenida fechada, trânsito lento.",
                "The concert is on 02/24/2025.", "My birthday is soon.", "O documento precisa de uma assinatura.",
                "The package arrived on Maple Street.", "11/02/2026", "A entrega será em 18 de março de 2027.")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
        String text = "Rua Azul, 120, CPF 000.000.000-00";
        assertThat(detector.detect(text)).containsExactly(
                new Detector.Hit("ADDRESS", 0, 13), new Detector.Hit("CPF", 19, 33));
    }
}

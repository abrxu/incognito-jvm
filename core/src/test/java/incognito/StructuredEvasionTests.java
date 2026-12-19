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

class StructuredEvasionTests {

    private final Detector rules = DetectionProfile.PERFORMANCE.detector(null);

    static Stream<Arguments> values() {
        return Stream.of(
                arguments("DATE_OF_BIRTH", "Date of birth: ", "1990-10-02", "T00:00:00Z"),
                arguments("DATE_OF_BIRTH", "Birth   date: ", "03/18/2008", "."),
                arguments("DATE_OF_BIRTH", "Aniversário registrado em ", "dois de dezembro de mil novecentos e noventa e um", "."),
                arguments("DATE_OF_BIRTH", "nascimento teste ", "19/11/1980", "."),
                arguments("DATE_OF_BIRTH", "born ", "April\u200b5,\u200b1988", "."),
                arguments("ADDRESS", "Deliver to ", "31\u200bOak Street", "."),
                arguments("ADDRESS", "Para ", "Rua\u200bdo Sol, 12", "."),
                arguments("ADDRESS", "Para ", "Rua das Flores, 15\u200bap 4", "."),
                arguments("CREDIT_CARD", "Card ", "4000\u202f0000\u00a00000\u20090000", "."),
                arguments("DOCUMENT", "Cartão do SUS ", "000 0000 1111 0000", "."),
                arguments("DOCUMENT", "CNS: ", "000000011110000", "."),
                arguments("PHONE", "Meu celular é ", "40 9 83 17 50 64", ", por favor."),
                arguments("PHONE", "Contato ", "00 00000 1573", "."),
                arguments("PHONE", "Número ", "55.00.00000.5846", "."),
                arguments("DRIVER_LICENSE", "License ", "TX-5-991-204", "."),
                arguments("DOCUMENT", "Shipment ", "TEST-401-95", "."),
                arguments("DOCUMENT", "Reservation ", "ABC-0112", "."),
                arguments("PASSPORT", "Documento de viagem, anote na ficha como ", "ZY 001 842", "."),
                arguments("PASSPORT", "Passport: ", "AA1000", "\u200bUSD"),
                arguments("PASSPORT", "Passport: ", "A\u200bb-1 2 3 4", "."),
                arguments("DATE_OF_BIRTH", "{\"diaNascimento\":\"", "1982-12-17", "\"}"),
                arguments("DATE_OF_BIRTH", "🧾 <record date_of_birth='", "1991/02/03", "'/>"),
                arguments("DATE_OF_BIRTH", "<dataNascimento>", "０７‑０１‑１９９３", "</dataNascimento>"),
                arguments("DATE_OF_BIRTH", "Nacida el ", "1988-06-15", "."),
                arguments("DATE_OF_BIRTH", "O nascimento foi ", "19 de junho de 1979", "."),
                arguments("DATE_OF_BIRTH", "Seu nascimento consta como ", "22/12/1989", "."),
                arguments("DATE_OF_BIRTH", "DOB: ", "4 May 1998", "."),
                arguments("DATE_OF_BIRTH", "DOB correction — ", "03/26/1979", "."),
                arguments("DATE_OF_BIRTH", "Data de nascimento corrigida: ", "13-02-1999", "."),
                arguments("DATE_OF_BIRTH", "{\"diaNascimento\":\"", "dezessete do doze de oitenta e dois", "\"}"),
                arguments("DATE_OF_BIRTH", "Nasci em ", "vinte e três do sete de dois mil e seis", "."),
                arguments("DATE_OF_BIRTH", "Born ", "18th Dec ’91", ", near the coast."),
                arguments("DATE_OF_BIRTH", "They typed my birthday wrong. It should be ", "１９９８／０７／２１", "."),
                arguments("DATE_OF_BIRTH", "Nasci em ", "quatro de maio de mil novecentos e oitenta e três", "."),
                arguments("DATE_OF_BIRTH", "Data de nascimento: ", "vinte e dois de abril de dois mil e três", "!"),
                arguments("CEP", "CEP: ", "０００３０‑１２７", "."),
                arguments("CEP", "O código postal de casa? ", "00 123 456", "."),
                arguments("CNPJ", "Empresa ", "３３３３３３３３３３３３３３", "."),
                arguments("CNPJ", "CNPJ: ", "00.000.038 / 0000 - 01", "."),
                arguments("SSN", "SSN ", "000  /  12  /  0123", "."),
                arguments("PASSPORT", "Passport no. ", "B 0 0 0 1 2 3 4 5", "."),
                arguments("PASSPORT", "Passaporte nº ", "AZ 000 810", "."),
                arguments("IP_ADDRESS", "IP: ", "198[.]51[.]100[.]9", "!"),
                arguments("ADDRESS", "Moving to ", "81 N. Hilltop St., Unit #3", " next month."),
                arguments("ADDRESS", "Mail to ", "52½ Zephyr Mews, Flat 2B", "."),
                arguments("ADDRESS", "Enviar para ", "Tv. das Estrelas, 0-B, fundos", "."),
                arguments("RG", "Atualize o RG para ", "00000000-0", "."),
                arguments("PHONE", "📱 Their number, digit by digit: ", "2 0 2 5 5 5 0 1 1 3", "!"),
                arguments("PHONE", "Please call ", "1 212 555 0117", " on Monday."),
                arguments("PHONE", "Work phone: ", "２１２ ５５５ ０１０７", "."),
                arguments("IP_ADDRESS", "IP=", "192.0.2.91", "."),
                arguments("IP_ADDRESS", "IP=", "2001:db8:21::18", "."),
                arguments("IP_ADDRESS", "Connect [", "2001:db8:0:0:0:1:1:3", "]:8000"),
                arguments("IP_ADDRESS", "O IP é ", "２００１:ｄｂ８::９", "."),
                arguments("DOCUMENT", "File number: ", "CASE-902-422", " updated."),
                arguments("DOCUMENT", "Invoice ", "BB 512-486", " was paid."),
                arguments("DOCUMENT", "The claim for Miles Nolan is ", "GX-2914", "."),
                arguments("DOCUMENT", "Protocolo: ", "BR-00512", "."),
                arguments("DRIVER_LICENSE", "Driver's license: ", "D-00-456-555", "."),
                arguments("PASSPORT", "Passaporte: ", "XX 8123400", "."),
                arguments("PHONE", "Me ligue no ", "+55 (00) 00000-1234", "."),
                arguments("ADDRESS", "📦 ", "Alameda das Cartas, 34, bloco B, apto. 5", "."),
                arguments("ADDRESS", "Para ", "Rua Sabiá, 0, casa A, Vila Amarela", ", com CEP."),
                arguments("ADDRESS", "To ", "130 Moon Crescent, Flat 11, Light City, ZZ 78900", "."),
                arguments("ADDRESS", "For delivery: ", "13 Orange Way, Apt 3", "."),
                arguments("IBAN", "Refund via ", "GB00 EXAM 0000 0000 1122 33", " for the policy."),
                arguments("IBAN", "IBAN ", "PT00 0000 0000 1111 0000 0000 0", "."),
                arguments("IBAN", "IBAN: ", "de00000000001111222233", " on file."),
                arguments("IBAN", "📦 ", "GB00\u200bEXAM00000000112233", "."));
    }

    @ParameterizedTest
    @MethodSource("values")
    void protectsEveryCharacterAndRestoresTheOriginal(String type, String prefix, String value, String suffix) {
        String text = prefix + value + suffix;
        var hits = rules.detect(text);
        var expected = new Detector.Hit(type, prefix.length(), prefix.length() + value.length());
        assertThat(new StructuredDataDetector().detect(text)).containsExactly(expected);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().type()).isIn(type, "SENSITIVE");
        assertThat(hits.getFirst().start()).isEqualTo(expected.start());
        assertThat(hits.getFirst().end()).isEqualTo(expected.end());
        try (var scope = new Scope()) {
            var message = scope.detectAndProtect(text, rules);
            assertThat(message.text()).isEqualTo(prefix + message.tokens().getFirst() + suffix);
            assertThat(scope.restore(message.text(), Set.copyOf(message.tokens()))).isEqualTo(text);
        }
    }

    @Test
    void invisibleBoundaryDoesNotJoinAdjacentPaymentCards() {
        String input = "4111111111111111\u20604242424242424242";
        assertThat(rules.detect(input)).containsExactly(new Detector.Hit("CREDIT_CARD", 0, 16),
                new Detector.Hit("CREDIT_CARD", 17, 33));
    }

    @Test
    void protectsLabeledCardExpirySeparatelyFromBirthDates() {
        String input = "Card 4000 0000 0000 0000, expiration 08/31/1993.";
        assertThat(rules.detect(input)).containsExactly(new Detector.Hit("CREDIT_CARD", 5, 24),
                new Detector.Hit("CREDIT_CARD_EXPIRY", 37, 47));
    }

    @Test
    void keepsDeliveryAndReleaseDatesAndUnrelatedCodesPublic() {
        for (String text : List.of("A saída foi 07-12-2027.", "Order correction — 03/26/1979.", "A entrega foi dezessete do doze de oitenta e dois.", "{\"diaEntrega\":\"1982-12-17\"}",
                "The release date is 13 May 2028.", "GB00 UNIT TEST", "Call 3 4 2.", "IBAN is missing.",
                "O erro HTTP 500 apareceu no dia 18/02/2024.", "The series is AB12 EXAM 1234.",
                "My birthday is next month. Delivery date 12/08/2034.", "A consulta foi em 1999/07/05.",
                "The version is 8.10.24.", "Code 999.1.2.3.", "Invalid 2001::db8::1 and 08:10:42.",
                "Catalog codes CL-1723 or AA-1224.", "Order is still pending.", "Product expiration 08/31/1993.", "License version 2.1.", "HTTP 403 and error 005.")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
    }
}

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

class AlphanumericCnpjTests {

    static Stream<Arguments> examples() {
        return Stream.of(
                arguments("Fature para ", "2N.P47.R0Y/00B1-70", "."),
                arguments("CNPJ da empresa: ", "2NP47R0Y00B170", " no boleto."),
                arguments("🧾 Atualize a nota com o CNPJ nº ", "2NP47R0Y00B170", ", por favor."),
                arguments("Cadastro no CNPJ n.º: ", "2NP47R0Y00B170", "."),
                arguments("{\"cnpj nº\":\"", "B5J71Y0Z00A218", "\"}"),
                arguments("O CNPJ do fornecedor N.°", "B5J71Y0Z00A218", " saiu na segunda via."),
                arguments("🧾 {\"cnpj\":\"", "azf3j0vcxy5500", "\"}"),
                arguments("Tax ID ", "ＡＢ.Ｖ６Ｚ.Ｋ００／ＸＹ５５−９９", "!"),
                arguments("CNPJ: ", "NZT00000000000", ", pendente."),
                arguments("Emitente ", "ZX.3T2.9YL / 0\u200b0YY - 00", "."));
    }

    @ParameterizedTest
    @MethodSource("examples")
    void coversTheEntireRegistrationIncludingLettersAndUnverifiedCheckDigits(String before, String value, String after) {
        var text = before + value + after;
        var expected = new Detector.Hit("CNPJ", before.length(), before.length() + value.length());
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(expected);
            try (var scope = new Scope()) {
                var message = scope.detectAndProtect(text, detector);
                assertThat(message.text()).isEqualTo(before + message.tokens().getFirst() + after);
                assertThat(scope.restore(message.text(), Set.copyOf(message.tokens()))).isEqualTo(text);
            }
        }
    }

    @Test
    void requiresACueForCompactCodesAndRespectsFieldBoundaries() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (var text : List.of("SKU 2NP47R0Y00B170", "CNPJ: 2NP47R0Y00B1709", "CNPJ: 2NP47R0Y00B17B",
                "X2N.P47.R0Y/00B1-70", "2N.P47.R0Y/00B1-70X", "CNPJ pendente, produto 2NP47R0Y00B170",
                "Produto nº 2NP47R0Y00B170", "CNPJ nº do lote 2NP47R0Y00B170", "CNPJ nº 2NP47R0Y00B170A",
                "CNPJ nº: lote 2NP47R0Y00B170", "CNPJ nº: 2NP47R0Y00B170A", "Produto nº: 2NP47R0Y00B170")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }
}

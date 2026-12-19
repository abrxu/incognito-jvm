package incognito;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PostalAddressTests {

    private final Detector detector = new PostalAddressDetector();

    @ParameterizedTest
    @ValueSource(strings = {
            "Rua Azul, 12A",
            "Rua das Flores, 15 ap 4",
            "Viela das Sombras Cintilantes, lote 16, quadra 7, Bairro Inventado",
            "Travessa dos Cristais, 9-B, bloco D, apto. 14",
            "Beco do Girassol, 83c, Bairro Vale das Águas",
            "Alameda do Lago, quadra 9, lote 7, Cidade Nova - MG, 00000-210",
            "85 Cedar Loop, Pinehaven, TX 75042",
            "27 Willow Arcade, Grayford, IL 60618",
            "6 Foxglove Rise, Alderwick, NC 27109",
            "140 Slate Wharf, Brookmere, WA 98106",
            "78 maple bend, suite 8, grand rapids, mi 00001-8481",
            "35 North Star Loop",
            "41 Bell Wharf, Flat 7"
    })
    void coversTheEntireAddressWithoutIncludingTheNextField(String address) {
        String prefix = "🏡 ";
        String text = prefix + address + ", ID 018858.";
        assertThat(detector.detect(text)).containsExactly(
                new Detector.Hit("ADDRESS", prefix.length(), prefix.length() + address.length()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The commute takes 15 minutes to drive.",
            "Forecasts predict a 12 percent rise in sales.",
            "We recorded 6 clicks per loop.",
            "I saw 5 games in the arcade.",
            "I walked from Cedar Loop to Willow Arcade.",
            "The parcel is still at the depot in San Jose, CA 95112.",
            "A viela das orquídeas está em reforma.",
            "Os lotes ficam na quadra 10 do bairro.",
            "A rua está fechada desde ontem.",
            "Rua Azul, 12ABCD."
    })
    void ignoresMessagesWithoutAStreetAndHouseNumber(String text) {
        assertThat(detector.detect(text)).isEmpty();
    }
}

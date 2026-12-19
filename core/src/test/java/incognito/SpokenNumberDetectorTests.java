package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SpokenNumberDetectorTests {
    private final Detector detector = new SpokenNumberDetector();

    @Test
    void detectsSpokenCountryPrefixes() {
        assertMatches("O contato é mais cinco cinco, zero zero, zero zero zero zero zero, três um oito nove.",
                "mais cinco cinco, zero zero, zero zero zero zero zero, três um oito nove");
        assertMatches("Try plus one, two zero two, five five five, zero one one nine.",
                "plus one, two zero two, five five five, zero one one nine");
        assertMatches("Ligue para + cinco cinco, onze não é um dígito.");
        assertMatches("Use +one two oh two five five five oh one one nine.",
                "+one two oh two five five five oh one one nine");
        assertMatches("plus one, two zero two, five five five, zero one one nine, plus one, two one two, five five five, zero one two three",
                "plus one, two zero two, five five five, zero one one nine", "plus one, two one two, five five five, zero one two three");
    }

    @Test
    void detectsLabeledAndExplicitlyGroupedPhoneNumbers() {
        assertMatches("phone: two oh two five five five zero one one nine; Tel: dois um nove oito sete seis cinco quatro três dois um.",
                "two oh two five five five zero one one nine", "dois um nove oito sete seis cinco quatro três dois um");
        assertMatches("O telefone é nove meia oito sete meia, quatro três dois um.",
                "nove meia oito sete meia, quatro três dois um");
        assertMatches("Reach the team at two zero two, five five five, zero one one nine.",
                "two zero two, five five five, zero one one nine");
        assertMatches("O contato é dois um, nove oito sete seis cinco, quatro três dois um.",
                "dois um, nove oito sete seis cinco, quatro três dois um");
    }

    @Test
    void handlesRepeatedAndMixedDigitsInPhoneContext() {
        assertMatches("Call me at (two oh two) triple five, oh double one nine.",
                "(two oh two) triple five, oh double one nine");
        assertMatches("Telefone: (11) nove duplo oito 76-4321.", "(11) nove duplo oito 76-4321");
        assertMatches("phone number: 202 five five five 0199.", "202 five five five 0199");
        assertMatches("WhatsApp: 21 nove oito sete seis cinco 4321.", "21 nove oito sete seis cinco 4321");
    }

    @Test
    void recognizesDedicatedAreaCodeAndDialingPrefixes() {
        assertMatches("não liga agora! anota o fixo zero onze, dois zero zero zero, zero um sete três, chama depois das seis",
                "zero onze, dois zero zero zero, zero um sete três");
        assertMatches("Meu telefone fixo é zero vinte e um, dois três quatro cinco, meia sete oito nove.",
                "zero vinte e um, dois três quatro cinco, meia sete oito nove");
        assertMatches("Telefone: trinta e um, duplicou as informações.");
        assertMatches("Celular: mais cinquenta e cinco, oitenta e cinco, nove oito sete seis cinco, quatro três dois um.",
                "mais cinquenta e cinco, oitenta e cinco, nove oito sete seis cinco, quatro três dois um");
        assertMatches("Call me back on one two one two, five five five, zero one four nine after the shift, thanks!",
                "one two one two, five five five, zero one four nine");
        assertMatches("Try one two zero six, five five five, zero one two eight.",
                "one two zero six, five five five, zero one two eight");
        assertMatches("Try two two zero six, five five five, zero one two eight.");
        assertMatches("The example is vinte e um, dois três quatro cinco, seis sete oito nove.");
        assertMatches("Phone: two three four five six sete vinte e um nove.");
    }

    @Test
    void preservesExactOriginalSpansAndRestoresEscapedWords() {
        String value = "mais cinco cinco, zero zero, zero zero zero zero zero, tre\u0302s um oi\u200bto nove";
        String text = "📱 Número: " + value + ".";
        assertMatches(text, value);
        assertMatches("📞 ＰＬＵＳ one, two zero two, five five five, zero one one nine.",
                "ＰＬＵＳ one, two zero two, five five five, zero one one nine");
        try (var scope = new Scope()) {
            var protectedText = scope.detectAndProtect(text, detector);
            assertThat(protectedText.text()).matches("📱 Número: <PHONE:[a-f0-9]{32}>[.]");
            assertThat(scope.restore(protectedText.text(), Set.copyOf(protectedText.tokens()))).isEqualTo(text);
        }
    }

    @Test
    void distinguishesDictatedDocumentsFromPhones() {
        String cpf = "zero zero zero, oito quatro um, seis dois cinco, zero zero";
        String ssn = "oh oh oh, one two, double three four five";
        String cnpj = "zero zero, 123, quatro cinco seis, zero zero zero um, zero zero";
        for (var example : List.of(List.of("CPF como ", cpf, "CPF"), List.of("SSN: ", ssn, "SSN"),
                List.of("CNPJ é ", cnpj, "CNPJ"), List.of("CPF ", cpf.replace(" ", "\u200b"), "CPF"))) {
            var text = example.get(0) + example.get(1);
            assertThat(detector.detect(text)).containsExactly(new Detector.Hit(example.get(2), example.get(0).length(), text.length()));
        }
        assertThat(detector.detect("A soma deu " + cpf)).isEmpty();
        assertThat(detector.detect("O CPF é zero zero quatro seis")).isEmpty();
    }

    @Test
    void avoidsMathLooseNumbersAndOverlongSequences() {
        for (String text : List.of("one plus one equals two", "dois mais cinco dá sete", "one two three four five six seven eight nine ten",
                "um dois três quatro cinco seis sete oito nove zero", "one two three four five six seven eight nine zero",
                "the PIN is two zero two five five five", "phone: two zero two", "phone: two zero two five five five zero one one nine seven six",
                "plus one two zero two five five five zero one one nine six", "mais cinco cinco zero zero zero zero zero zero zero zero zero zero zero nove",
                "the code is 202 five five five 0199", "phone: double 123456789", "phone: 2025550199",
                "phone: two zero two\nfive five five zero one one nine", "plus one two hundred and two", "one plus two three four five six seven eight nine zero one")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    private void assertMatches(String text, String... values) {
        assertThat(detector.detect(text)).containsExactly(java.util.Arrays.stream(values)
                .map(value -> new Detector.Hit("PHONE", text.indexOf(value), text.indexOf(value) + value.length()))
                .toArray(Detector.Hit[]::new));
    }
}

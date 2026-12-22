package incognito;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class OcrPhoneTests {

    static Stream<Arguments> phones() {
        return Stream.of(
                arguments("📱 Te1ef0ne residencial — ", "( 2 I ) 32 O1–O1 45"),
                arguments("Ｃｅｌｕｌａｒ：\r\n  ", "（１１）９７３\u200b４Ｏ‑𝟎１２３"),
                arguments("T E L. / C E L.: ", "+ 5 5 (O O) 9 78 3O-\n12 l4"),
                arguments("F0ne (com DDD): ", "O11 9 7842.3O15"),
                arguments("C0ntat0 nº ", "55 31 9O003 O2I4"),
                arguments("WhatsApp: ", "+55\u202f(4I)\n99O45—1O23"),
                arguments("TeI. comercial (DDD): ", "(+55) 4I/9.22O7-86I3"),
                arguments("What5App: ", "+5S (3O) 9 78B2-45S6"),
                arguments("Cel. p/ contato ", "00 55 (6I) 9\n2O73-6O98"),
                arguments("Contato principal: ", "(0I1) 9 732O-5654"),
                arguments("Tel. (DDI + DDD): ", "+55 (5I) 9 28O1-6I48"),
                arguments("Pode me ligar no ", "4I 9 56I8-457O"),
                arguments("Meu celular é ", "9 678O-12l4"),
                arguments("Me ligue no ", "(O1) 31I2 - 3884"),
                arguments("Tel: ", "I1 9 22O7 86I 3"),
                arguments("Tel: ", "I1 9 22O7 86I O"),
                arguments("Phone: ", "1 2O2 555 012 3"),
                arguments("Fone: ", "2I 9 9780 112 3"),
                arguments("Ligue para ", "38O4-5O08"),
                arguments("Ph0ne No. # ", "+1 (2 O 2) 55 5-Ol73"),
                arguments("Work phone: ", "+I (2O2) 555-01S4"),
                arguments("My mob1le number is ", "2O2.555.O183"),
                arguments("Call me back at ", "(2O2) 555-\r\nO134"),
                arguments("Reach me at ", "555-Ol83"),
                arguments("Phone: ", "555 O1Z3"),
                arguments("Call me at ", "555 O1l3"),
                arguments("Please call us back on ", "555 O12Z"),
                arguments("Voicemail: ", "555 Ol23"),
                arguments("Voicemail from ", "555 O1Z3"),
                arguments("Contact number: ", "555 O1Z3"),
                arguments("Callback number: ", "555 O1Z3"),
                arguments("Call back at ", "555 0123"),
                arguments("Leave a voice mail at ", "(2O2) 555-O1Z3"),
                arguments("Missed call from ", "2O2 555 O123"),
                arguments("Chamada de ", "(I1) 9 4Z18-33O4"),
                arguments("📱 ", "+55 (I1) 9 4Z18-33O4"),
                arguments("Disponível em ", "+55 2I 312O 455Z"),
                arguments("", "+1 (2O2) 555-O1Z3"),
                arguments("📞 ", "＋１ ２Ｏ２.５５５.Ｏ１Ｚ３"),
                arguments("Office: ", "+1 2O2 555 O123"),
                arguments("📱 ", "+55 (4I) 9 88O1–\r\n12Z4"));
    }

    @ParameterizedTest
    @MethodSource("phones")
    void restoresOnlyThePhoneVerbatim(String before, String phone) {
        String text = before + phone + ".";
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(detector.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PHONE", before.length(), before.length() + phone.length()));
            try (var scope = new Scope()) {
                var result = scope.detectAndProtect(text, detector);
                assertThat(result.text()).isEqualTo(before + result.tokens().getFirst() + ".");
                assertThat(scope.restore(result.text(), scope.referencesFor("PHONE", phone))).isEqualTo(text);
            }
        }
    }

    @Test
    void leavesAdjacentLabelsAndTimesVisible() {
        String prefix = "Nome Completo: Lia ";
        for (String label : List.of("Telefone Residencial: ", "Home Phone: ", "Número de Contato: ",
                "F0ne: ", "Voicemail: ")) {
            String phone = "(I1) 9O41 5632";
            String text = prefix + label + phone + " 9:30";
            int start = prefix.length() + label.length();
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, label)
                        .containsExactly(new Detector.Hit("PERSON", 15, 18),
                                new Detector.Hit("PHONE", start, start + phone.length()));
            }
        }
    }

    @Test
    void leavesNumericMailboxesAuthorizedAsEmail() {
        String label = "Contato: ";
        for (String email : List.of("9O234-15I7@example.org", "3O14-5912 [at] example [dot] org")) {
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(label + email)).as("%s %s", profile, email)
                        .containsExactly(new Detector.Hit("EMAIL", label.length(), label.length() + email.length()));
            }
        }
    }

    @Test
    void aForeignDialingCodeAfterAnExplicitLabelStillDelimitsTheName() {
        String text = "Full Name: Dana Phone No.: +44 20 7946 0958";
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(ignored -> List.of()).detect(text)).as(profile.name())
                    .filteredOn(hit -> hit.type().equals("PERSON"))
                    .containsExactly(new Detector.Hit("PERSON", 11, 15));
        }
    }

    @Test
    void aRequestVerbCanBePartOfANameBeforeAnAddress() {
        for (String name : List.of("Dana Call", "Ana Dial", "Lena Landline")) {
            String label = "Full Name: ";
            String address = "123 Elm Street";
            String text = label + name + " " + address;
            for (var profile : DetectionProfile.values()) {
                assertThat(profile.detector(ignored -> List.of()).detect(text)).as("%s %s", profile, name)
                        .containsExactly(new Detector.Hit("PERSON", label.length(), label.length() + name.length()),
                                new Detector.Hit("ADDRESS", text.indexOf(address), text.length()));
            }
        }
    }

    @Test
    void anAvailabilityNoteAfterTheLastDigitDoesNotStartAnEmail() {
        for (String phone : List.of("(11) 9 2222 333 4", "(I1) 9 2222 333 4", "+55 (11) 9 2222 333 4")) {
            String prefix = "Call " + phone;
            for (var profile : DetectionProfile.values()) {
                for (String note : List.of(" at 9:30", " at 9.am", " at noon", " at example.org")) {
                    assertThat(profile.detector(ignored -> List.of()).detect(prefix + note)).as("%s %s", profile, note)
                            .containsExactly(new Detector.Hit("PHONE", 5, prefix.length()));
                }
            }
        }
    }

    @Test
    void aCompletePhoneDoesNotTakeTheFirstLetterOfAnArticleOrMailbox() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            for (String phone : List.of("(11) 9234 5678", "(I1) 9234 5678", "(I1) 9234 56 78", "2O9 555 0123")) {
                String prefix = "Fone: " + phone;
                var number = new Detector.Hit("PHONE", 6, prefix.length());
                assertThat(detector.detect(prefix + " o canal")).as("%s %s", profile, phone)
                        .containsExactly(number);
                for (String mailbox : List.of("1@example.org", "I.Silva@example.org", "O+tag@example.org",
                        "1 [at] example [dot] org", "1 at example dot org", "1 (at) example (dot) org",
                        "1 arroba example ponto org", "1 {arroba} example {ponto} org",
                        "1 dot lee at example dot org", "1 [dot] lee [at] example [dot] org", "𝟏@example.org")) {
                    String text = prefix + " " + mailbox;
                    assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(number,
                            new Detector.Hit("EMAIL", prefix.length() + 1, text.length()));
                    try (var scope = new Scope()) {
                        var candidate = scope.detectAndProtect(text, detector);
                        assertThat(scope.restore(candidate.tokens().getLast(), scope.referencesFor("EMAIL", mailbox)))
                                .isEqualTo(mailbox);
                    }
                }
            }
        }
    }

    @Test
    void resolvesTwoMailboxBoundariesInOrderUsingOriginalOffsets() {
        String first = "(１1) 9２34 5\u200b678";
        String second = "2O9 555 0123";
        String firstEmail = "𝟏@example.org";
        String secondEmail = "1 at example dot org";
        String text = "📱 Fone: " + first + " " + firstEmail + "\nPhone: " + second + " " + secondEmail;
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(text, DetectionProfile.PERFORMANCE.detector(null));
            var tokens = result.tokens();
            assertThat(tokens).hasSize(4);
            assertThat(result.text()).isEqualTo("📱 Fone: " + tokens.get(0) + " " + tokens.get(1)
                    + "\nPhone: " + tokens.get(2) + " " + tokens.get(3));
            assertThat(scope.restore(tokens.get(1), scope.referencesFor("EMAIL", firstEmail))).isEqualTo(firstEmail);
            assertThat(scope.restore(tokens.get(2), scope.referencesFor("PHONE", second))).isEqualTo(second);
        }
    }

    @Test
    void preservesASeparatedFinalDigitBeforeATimeField() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            for (String line : List.of("Telephone: 555-O12 3", "Phone: (2O2) 555-O12 3", "Fone: 38O4-5O0 8",
                    "Phone: 1 2O2 555 O12 3", "Fone: 2I 9 9780 112 3", "Fone: 2I 9 9780 112 1",
                    "+1 2O2 555 O12 3", "+1 2O2 555 O12 1")) {
                int start = line.startsWith("+") ? 0 : line.indexOf(": ") + 2;
                var phone = new Detector.Hit("PHONE", start, line.length());
                for (String next : List.of(" Time of call: 10:00", " Time Zone: ET", " Time: 9:00",
                        " Time responsável: Vendas", " Fuso Horário: UTC")) {
                    assertThat(detector.detect(line + next)).as("%s %s", profile, line + next).containsExactly(phone);
                }
            }
        }
    }

    @Test
    void keepsAnAdjacentHouseNumberInItsOwnAddress() {
        for (String cue : List.of("Voicemail: ", "Phone: ")) {
            for (String phone : List.of("555 O1Z3", "555 0123", "555 01Z3")) {
                for (String house : List.of("8", "12", "123", "1234")) {
                    String address = house + " Main Street";
                    String text = cue + phone + " " + address;
                    for (var profile : DetectionProfile.values()) {
                        var detector = profile.detector(ignored -> List.of());
                        assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(
                                new Detector.Hit("PHONE", cue.length(), cue.length() + phone.length()),
                                new Detector.Hit("ADDRESS", text.indexOf(address), text.length()));
                    }
                }
            }
        }
    }

    @Test
    void prefersAnIntactPhoneWhenTheHouseNumberStartsAfterIt() {
        for (String phone : List.of("011 3456 7890", "011 3O56 7890", "11 93756 7890")) {
            String cue = "Telefone: ";
            for (String number : List.of("1", "23", "123")) {
                String address = number + " Main Street";
                String text = cue + phone + " " + address;
                assertThat(DetectionProfile.PERFORMANCE.detector(null).detect(text)).as(text).containsExactly(
                        new Detector.Hit("PHONE", cue.length(), cue.length() + phone.length()),
                        new Detector.Hit("ADDRESS", text.indexOf(address), text.length()));
            }
        }
        for (String command : List.of("Call 2O9 555 1234", "Call 209 555 1234")) {
            for (String count : List.of(" 1 time per day", " 1 time today", " 1 time only", " 1 time.",
                    " 1 time daily", " 1 time weekly", " 1 time before noon", " 1 time last week",
                    " 1 time if possible", " 2 times daily", " 2 vezes por dia")) {
                assertThat(DetectionProfile.PERFORMANCE.detector(null).detect(command + count))
                        .as(command + count).containsExactly(new Detector.Hit("PHONE", 5, command.length()));
            }
        }
    }

    @Test
    void leavesTimesAndAdjacentMailboxesOutsideScannedNumbers() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            for (String prefix : List.of("+55 (I1) 9Z34 5678", "+1 2O2 555 O1Z3", "Phone: 555 O1Z3")) {
                int start = prefix.startsWith("+") ? 0 : 7;
                var phone = new Detector.Hit("PHONE", start, prefix.length());
                for (String note : List.of(" 9:30", " 3 times", " o canal")) {
                    assertThat(detector.detect(prefix + note)).as("%s %s", profile, prefix + note)
                            .containsExactly(phone);
                }
                for (String email : List.of("1@example.org", "123@example.org", "123 [at] example [dot] org")) {
                    String text = prefix + " " + email;
                    assertThat(detector.detect(text)).as("%s %s", profile, text).containsExactly(phone,
                            new Detector.Hit("EMAIL", prefix.length() + 1, text.length()));
                    try (var scope = new Scope()) {
                        var result = scope.detectAndProtect(text, detector);
                        assertThat(scope.restore(result.tokens().getLast(), scope.referencesFor("EMAIL", email)))
                                .isEqualTo(email);
                    }
                }
            }
        }
    }

    @Test
    void aSpacedLocalPhoneLabelDelimitsAName() {
        for (var profile : DetectionProfile.values()) {
            String text = "Full Name: Dana Voice Mail: 555 O1Z3";
            assertThat(profile.detector(ignored -> List.of()).detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PERSON", 11, 15), new Detector.Hit("PHONE", text.indexOf("555"), text.length()));
        }
    }

    @Test
    void aLocalNumberNeedsAnExplicitPhoneCueAndCompleteGroups() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("555 O1Z3", "ID: 555 O1Z3", "Contact: 555 O1Z3", "Call ID: 555 O1Z3",
                "Phone: 555 O1Z", "Phone: 555 O1Z33", "Phone: 555 O1Z3A", "Phone: 555 O1Z3-4",
                "Phone: 2O2 555 O18", "Phone: 555 O1Z 9:30", "Voicemail PIN: 555 O1Z3",
                "Phone: 555 O1Z3 45", "Phone: 555 BOSS", "Voicemail: 555 O1Z3_id")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void rejectsAmbiguousPrefixesIncompleteNumbersAndExpressions() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("1 2O2 555 O123", "55 (I1) 9 4Z18-33O4", "+I 2O2 555 O123",
                "+5S 2I 3O42-1Z34", "+1 (2O2) 555 O12", "+55 (I1) 9 4Z18-33O", "+1 2O2 555 O123A",
                "REF+1 2O2 555 O123", "SKU-+1 2O2 555 O123", "SKU: +1 2O2 555 O123",
                "Ref.: +1 2O2 555 O123", "Cód.: +55 (I1) 9 4Z18-3304",
                "12 +1 2O2 555 O123", "2 + 1 2O2 555 O123", "x + 1 2O2 555 O123", "x + 1 2O2 555 O123 = y",
                "x=+1 2O2 555 O123", "+55 (I1) 9 4Z18-33O4-REF", "+1.2O2.555.O123.csv", "+1 2O2 555 O123/4",
                "+1 (OOO) III-1Z3O", "+1 2O2 555 BOSS", "+1 2O2 555 O12 9:30", "+1 2O2 555 O12 3 times",
                "+1 2O2 555 O123 456")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }

    @Test
    void rejectsUnlabeledCodesAndMalformedFields() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (String text : List.of("Peça (I1) 9O401–5632", "Pedido nº TEL9O401-5632", "SKU-CEL9O401-5632",
                "SKU TEL-3O14-5912", "Peça PH-555-Ol12", "REF-CEL: 9O401-5632", "Protocolo CEL-9O401-5632",
                "Referência 3O14-5912", "Número: 3O14-5912", "Contato pendente. Lote 3O14-5912",
                "WhatsApp: indisponível\n3O14-5912", "Ligue para 3O14-5912-B", "Fone: 9O401-5632X",
                "F0ne: 9O401-56321", "Contato: (OI) OOOI-I2O3 Sala 201", "Phone: (2O2) 555-O18",
                "Phone:\n\n2O2-555-O183", "Contact ID: 2O2-555-O183", "Contato: 12/03/2O26")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
    }
}

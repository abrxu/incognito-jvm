package incognito;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DetectionProfileTests {

    @Test
    void distinguishesCatalogEntriesAndAttachedLabelsFromPrivateRecords() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (var text : List.of("The accessory is indexed under part 000-47-2385.",
                "The kit is listed under stock code 000-47-2385.",
                "Independent review of the drill marked 000-47-2385.",
                "The pump marked 000-47-2385. Ready for international shipping.",
                "Part 000-47-2385 | qty: 4", "Hinges | part 000-47-2385 | quantity 2",
                "The motor in the shed bears serial number 000-47-2385.",
                "The asset tag on the spare unit reads 000-47-2385.")) {
            assertThat(rules.detect(text)).as(text).isEmpty();
        }
        for (var text : List.of("The record was filed under part 000-47-2385.",
                "The kit is listed under stock code 000-47-2385. It doubles as a student ID.",
                "The document bears serial number 000-47-2385.", "It has serial number 000-47-2385.",
                "Part 000-47-2385 | pending", "Part 000-47-2385 | qty 3. Call me.",
                "The asset tag on the laptop reads 000-47-2385. This is an SSA number.")) {
            int start = text.indexOf("000");
            assertThat(rules.detect(text)).as(text).containsExactly(new Detector.Hit("SSN", start, start + 11));
        }
        assertThat(rules.detect("Part 415-555-0139 | qty 2")).containsExactly(new Detector.Hit("PHONE", 5, 17));
    }

    @Test
    void retainsInventoryValuesUsedAsPrivateIdentifiers() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        String field = "The drill marked 000-47-2385.";
        for (var cue : List.of("E.I.N.", "I.T.I.N.", "T I N", "S.S.#", "Mara’s number", "Kai's ID",
                "The SSA number", "The S.S.A. number", "The applicant number", "The student number",
                "The resident code", "The dependent number", "The national number",
                "The ID on file", "The I.D. on file", "The personal ID")) {
            assertThat(rules.detect(field + "\n" + cue + " is the same.")).as(cue)
                    .containsExactly(new Detector.Hit("SSN", 17, 28));
        }
    }

    @Test
    void requiresPhysicalMarkingsOrInventoryFieldsForOperationalCodes() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            for (var text : List.of("Find the motor marked 000-47-2385.",
                    "Move the cabinet with a red tag 000-47-2385 upstairs.",
                    "Inspect the pump bearing the stamp 000-47-2385.",
                    "The motor part ID 000-47-2385.",
                    "Equipment ID: 000-47-2385.",
                    "Where is the drill with barcode 000-47-2385?",
                    "We shipped two boxes of product 000-47-2385.",
                    "Conveyor, asset 000-47-2385, awaiting repair.",
                    "Stock item 000-47-2385 — replacement fuse.",
                    "Box of parts (catalog no. 000-47-2385), unopened.")) {
                assertThat(detector.detect(text)).as("%s: %s", profile, text).isEmpty();
            }
            for (var text : List.of("The form marked 000-47-2385.", "Asset 000-47-2385.",
                    "Product 000-47-2385.", "Two boxes of product 000-47-2385. Call me.",
                    "000-47-2385 | spare | unavailable", "The pump marked 000-47-2385-12.",
                    "The pump marked 000-47-2385.\nThat is an S.S.N.",
                    "Student ID on the laptop marked 000-47-2385.",
                    "The drill marked 000-47-2385. The SSA number is the same.",
                    "Use the ID on the laptop marked 000-47-2385.",
                    "Worker badge on the motor marked 000-47-2385.",
                    "Contact for the cabinet with a red tag 000-47-2385.",
                    "Stock item 000-47-2385 — the buyer’s tax ID.")) {
                int start = text.indexOf("000");
                assertThat(detector.detect(text)).as("%s: %s", profile, text)
                        .containsExactly(new Detector.Hit("SSN", start, start + 11));
            }
            assertThat(detector.detect("The pump marked 415-555-0117."))
                    .containsExactly(new Detector.Hit("PHONE", 16, 28));
        }
        var custom = Detector.pattern("SSN", Pattern.compile("000-47-2385"));
        var profile = DetectionProfile.BALANCED.detector(custom);
        assertThat(profile.detect("The pump marked 000-47-2385."))
                .containsExactly(new Detector.Hit("SSN", 16, 27));
        var combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), custom);
        assertThat(combined.detect("The pump marked 000-47-2385."))
                .containsExactly(new Detector.Hit("SSN", 16, 27));
    }

    @Test
    void distinguishesLabeledEquipmentFromPrivateSerialNumbersAndMixedRecords() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (var text : List.of("The forklift asset tag 000-19-6748 is on the left.",
                "Move the cabinet with asset tag 000-18-4243 to storage.",
                "The inventory lists the cabinet under asset tag 000-18-4243.",
                "A replacement for catalog number 000-18-4243 is available.",
                "Check the warehouse shelf label 010-48-2156 before unloading.",
                "The replacement belt stock no. 000-19-6748 is discontinued.")) {
            assertThat(detector.detect(text)).as(text).isEmpty();
        }
        for (var text : List.of("Serial number: 000-39-4852.", "My machine serial number 000-39-4852.",
                "The machine serial number 000-39-4852 is also a bank routing number.",
                "The warehouse bin code 000-39-4852 is the card number.",
                "The equipment ID 000-39-4852 is also an account number.",
                "Reference for this warehouse SKU: 000-39-4852.", "Machine ID: 000-39-4852.")) {
            int start = text.indexOf("000");
            assertThat(detector.detect(text)).as(text).containsExactly(new Detector.Hit("SSN", start, start + 11));
        }
        assertThat(detector.detect("The forklift asset tag 415-555-0191 is on the left."))
                .containsExactly(new Detector.Hit("PHONE", 23, 35));
    }

    @Test
    void keepsLabeledWarehouseCodesVisibleWithoutRemovingPhonesOrAmbiguousLots() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        for (var text : List.of("Warehouse SKU: 415-555-0135.", "Support line for this SKU: 415-555-0135.",
                "Telefone para este SKU: 415-555-0135.", "Warehouse SKU: 415-555-0135. That’s also my direct line.",
                "Warehouse SKU: 415-555-0135. Ring me at that number.", "Part number: 415-555-0135; sold individually.")) {
            int start = text.indexOf("415");
            assertThat(detector.detect(text)).as(text).containsExactly(new Detector.Hit("PHONE", start, start + 12));
        }
        for (var text : List.of("Reference for this SKU: 000-19-6748.", "Telefone para este SKU: 000-19-6748.",
                "Warehouse SKU: 000-19-6748. Llámame.", "Stock no. 000-19-6748. Ligue para mim.")) {
            int start = text.indexOf("000");
            assertThat(detector.detect(text)).as(text).containsExactly(new Detector.Hit("SSN", start, start + 11));
        }
        assertThat(detector.detect("Shelf label: 000-19-6748.")).isEmpty();
        assertThat(detector.detect("Lot 415-555-0135.")).containsExactly(new Detector.Hit("PHONE", 4, 16));
        assertThat(detector.detect("Phone for this SKU: 415-555-0135."))
                .containsExactly(new Detector.Hit("PHONE", 20, 32));
        assertThat(detector.detect("SKU: 415-555-0135. Call 415-555-0148."))
                .containsExactly(new Detector.Hit("PHONE", 5, 17), new Detector.Hit("PHONE", 24, 36));
    }

    @Test
    void protectsProductShapedIdentifiersAcrossPunctuationWhitespaceAndLines() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (var cue : List.of("SSN", "S.S.N.", "social-security", "Social  Security", "Soc. Sec.",
                "Social\\nSecurity", "tax id", "Taxpayer Identification Number", "ITIN", "TIN")) {
            var prefix = "My " + cue + " doubles as a U.S. stock number: ";
            assertThat(rules.detect(prefix + "000-50-1342.")).as(cue)
                    .containsExactly(new Detector.Hit("SSN", prefix.length(), prefix.length() + 11));
            assertThat(rules.detect("Use part 000-23-3359 for my " + cue + " number.")).as(cue)
                    .containsExactly(new Detector.Hit("SSN", 9, 20));
        }
    }

    @Test
    void distinguishesProductCodesFromSocialSecurityNumbersWithoutOverridingCustomEvidence() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        String inventory = "Stock number: 000-50-1342.";
        assertThat(rules.detect(inventory)).isEmpty();
        assertThat(rules.detect("My SSN doubles as stock number: 000-50-1342."))
                .containsExactly(new Detector.Hit("SSN", 32, 43));
        assertThat(rules.detect("Use part 000-23-3359 for my SSN."))
                .containsExactly(new Detector.Hit("SSN", 9, 20));
        assertThat(rules.detect("Use part 000-23-3359 for the stove.")).isEmpty();
        assertThat(rules.detect("Part 000-23-3359 replaces the old filter.")).isEmpty();
        assertThat(rules.detect("Part 000-02-9875 is my SSN.")).containsExactly(new Detector.Hit("SSN", 5, 16));
        assertThat(rules.detect("Stock number: 000-50-1342. Buyer SSN: 000-48-4573."))
                .containsExactly(new Detector.Hit("SSN", 14, 25), new Detector.Hit("SSN", 38, 49));
        var custom = Detector.pattern("CUSTOM", Pattern.compile("000-50-1342"));
        assertThat(DetectionProfile.BALANCED.detector(custom).detect(inventory))
                .containsExactly(new Detector.Hit("CUSTOM", 14, 25));
    }

    @Test
    void spanishRulesAreOptInAndRetainTheProfileForAllThreeModes() {
        String text = "Me llamo Luz. DNI: 00000000Z. demo@example.org";
        for (var profile : DetectionProfile.values()) {
            var original = profile.detector(ignored -> List.of());
            var combined = Detector.combine(original, Detector.spanish());
            assertThat(original.detect("Me llamo Luz.")).as(profile.name()).isEmpty();
            assertThat(combined.detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PERSON", 9, 12), new Detector.Hit("DOCUMENT", 19, 28),
                    new Detector.Hit("EMAIL", 30, 46));
        }
    }

    @Test
    void conflictingRegionalFormatsKeepTheEntireValueProtected() {
        var combined = Detector.combine(DetectionProfile.PERFORMANCE.detector(null), Detector.spanish());
        assertThat(combined.detect("DNI: 00000000X.")).containsExactly(new Detector.Hit("SENSITIVE", 5, 14));
        assertThat(combined.detect("Nacida el 01/02/1990.")).containsExactly(new Detector.Hit("DATE_OF_BIRTH", 10, 20));
    }

    @Test
    void performanceUsesOnlyLocalPatterns() {
        var rules = DetectionProfile.PERFORMANCE.detector(text -> {
            throw new AssertionError("Unexpected inference");
        });
        var text = "João, +55 (51) 99999-0000, 00.000.000/0000-00, CEP 00000-000, RG 00.000.000-X";
        assertThat(rules.detect(text)).extracting(hit -> text.substring(hit.start(), hit.end()))
                .containsExactly("+55 (51) 99999-0000", "00.000.000/0000-00", "00000-000", "00.000.000-X");
    }

    @Test
    void strictExtendsCoverageWithoutRelabelingContainedMatches() {
        Detector model = Detector.pattern("PERSON", Pattern.compile("João"));
        String text = "João da Silva, 00000000000, 12345678";
        var balanced = DetectionProfile.BALANCED.detector(model).detect(text);
        assertThat(balanced).extracting(Detector.Hit::type).containsExactly("PERSON", "CPF");
        var strict = DetectionProfile.STRICT.detector(model).detect(text);
        assertThat(strict).extracting(Detector.Hit::type).containsExactly("PERSON", "CPF", "DOCUMENT");
        assertThat(strict.getFirst().end()).isEqualTo("João da Silva".length());
    }

    @Test
    void fullNumberBeatsContainedDocumentFragmentsButNeverTruncatesCrossingEvidence() {
        String phone = "(00)90000-0012";
        Detector fragments = text -> List.of(new Detector.Hit("PHONE", 0, 10), new Detector.Hit("CPF", 10, phone.length()));
        Detector crossing = text -> List.of(new Detector.Hit("CPF", 10, text.length()));
        Detector custom = text -> List.of(new Detector.Hit("CUSTOM_ID", 0, text.length()));
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            assertThat(profile.detector(fragments).detect(phone)).containsExactly(new Detector.Hit("PHONE", 0, phone.length()));
            assertThat(profile.detector(crossing).detect(phone + "x")).containsExactly(new Detector.Hit("SENSITIVE", 0, phone.length() + 1));
            assertThat(profile.detector(custom).detect(phone)).containsExactly(new Detector.Hit("SENSITIVE", 0, phone.length()));
        }
        assertThat(Detector.combine(fragments, Detector.pattern("PHONE", Pattern.compile(".+"))).detect(phone))
                .containsExactly(new Detector.Hit("SENSITIVE", 0, phone.length()));
    }

    @Test
    void aLabeledPostalCodeOutranksAnAddressFragmentFromTheModel() {
        for (var prefix : List.of("📦 CEP: ", "código postal ", "CEP de entrega ", "\"cep\":\"")) {
            String text = prefix + "00000-871.";
            int start = prefix.length();
            var code = new Detector.Hit("CEP", start, start + 9);
            Detector fragments = ignored -> List.of(new Detector.Hit("CEP", start, start + 5),
                    new Detector.Hit("CEP", start + 5, start + 6), new Detector.Hit("ADDRESS", start + 6, start + 9));
            for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
                assertThat(profile.detector(fragments).detect(text)).as(prefix).containsExactly(code);
            }
        }
    }

    @Test
    void postalPreferenceKeepsUnlabeledCrossingAndCustomConflictsProtected() {
        String text = "CEP 00000-871.";
        var conflict = new Detector.Hit("SENSITIVE", 4, 13);
        Detector tail = ignored -> List.of(new Detector.Hit("ADDRESS", 10, 13));
        Detector full = ignored -> List.of(new Detector.Hit("ADDRESS", 4, 13));
        Detector crossing = ignored -> List.of(new Detector.Hit("ADDRESS", 10, 14));
        Detector custom = ignored -> List.of(new Detector.Hit("CUSTOM_ID", 10, 13));
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            assertThat(profile.detector(tail).detect("Ref 00000-871.")).containsExactly(conflict);
            assertThat(profile.detector(full).detect(text)).containsExactly(conflict);
            assertThat(profile.detector(crossing).detect(text)).containsExactly(new Detector.Hit("SENSITIVE", 4, 14));
            assertThat(profile.detector(custom).detect(text)).containsExactly(conflict);
            assertThat(Detector.combine(profile.detector(tail), tail).detect(text)).containsExactly(conflict);
        }
    }

    @Test
    void labelsDisambiguateTheSameDigitsWithoutDependingOnTheirValidity() {
        String digits = "00900000012";
        Detector guess = text -> List.of(new Detector.Hit("CPF", text.indexOf(digits), text.indexOf(digits) + digits.length()));
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(guess);
            for (String cue : List.of("Telefone no formato ", "Fone: ", "Celular é ", "Mobile number ", "Call back at ",
                    "WhatsApp: ", "O número de contato é ", "Contact number: ", "☎️ \"phone\":\"")) {
                assertThat(detector.detect(cue + digits)).as(cue)
                        .containsExactly(new Detector.Hit("PHONE", cue.length(), cue.length() + digits.length()));
            }
            assertThat(detector.detect("CPF: " + digits)).containsExactly(new Detector.Hit("CPF", 5, 16));
            for (String cue : List.of("CNH: ", "CNH n.º ", "CNH nº: ", "CNH n° = ", "\"CNH N.°\":\"")) {
                assertThat(detector.detect(cue + digits)).as(cue)
                        .containsExactly(new Detector.Hit("DRIVER_LICENSE", cue.length(), cue.length() + digits.length()));
            }
            assertThat(detector.detect("Documento: " + digits)).containsExactly(new Detector.Hit("DOCUMENT", 11, 22));
        }
    }

    @Test
    void documentEntryLabelsOutrankConflictingNumberTypes() {
        String text = "No campo “passaporte” digitei ZZ000184. A CNH tem o número de registro 00000000328.";
        int passport = text.indexOf("ZZ");
        int license = text.lastIndexOf(' ') + 1;
        Detector guesses = ignored -> List.of(new Detector.Hit("RG", passport, passport + 8),
                new Detector.Hit("CPF", license, license + 11));
        for (var profile : DetectionProfile.values()) {
            assertThat(profile.detector(guesses).detect(text)).as(profile.name()).containsExactly(
                    new Detector.Hit("PASSPORT", passport, passport + 8),
                    new Detector.Hit("DRIVER_LICENSE", license, license + 11));
        }
    }

    @Test
    void explicitLabelsBeatGuessesButDoNotResolveContradictoryFormats() {
        Detector guess = Detector.pattern("PHONE", Pattern.compile("\\d{11}"));
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(guess);
            assertThat(detector.detect("CPF: 11900000000")).containsExactly(new Detector.Hit("CPF", 5, 16));
            assertThat(detector.detect("CPF do cliente: 00 90000 0012")).containsExactly(new Detector.Hit("SENSITIVE", 16, 29));
            assertThat(detector.detect("CPF: 00 90000 0012")).containsExactly(new Detector.Hit("SENSITIVE", 5, 18));
            assertThat(detector.detect("Telefone: 009.000.000-12")).containsExactly(new Detector.Hit("SENSITIVE", 10, 24));
        }
        var custom = Detector.pattern("CUSTOM_ID", Pattern.compile("\\d{11}"));
        assertThat(DetectionProfile.BALANCED.detector(custom).detect("Telefone: 11900000000"))
                .containsExactly(new Detector.Hit("SENSITIVE", 10, 21));
    }

    @Test
    void preservesBothSidesOfAContactAndIdentifier() {
        var detector = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(detector.detect("Ligue para 3100-0080; CPF 000.000.000-00"))
                .containsExactly(new Detector.Hit("PHONE", 11, 20), new Detector.Hit("CPF", 26, 40));
        assertThat(detector.detect("Dial 555-0123, SSN 000-12-0001"))
                .containsExactly(new Detector.Hit("PHONE", 5, 13), new Detector.Hit("SSN", 19, 30));
        assertThat(detector.detect("Call 0000000000 4 times")).containsExactly(new Detector.Hit("PHONE", 5, 15));
        assertThat(detector.detect("A versão 3100-0080 foi liberada.")).isEmpty();
    }

    @Test
    void leavesAnAdjacentClockTimeOutsideThePhone() {
        for (var profile : DetectionProfile.values()) {
            var detector = profile.detector(ignored -> List.of());
            assertThat(Detector.combine(detector, Detector.spanish()).detect("+54 (11) 0000 0000 9:30"))
                    .as(profile.name()).containsExactly(new Detector.Hit("PHONE", 0, 18));
            assertThat(detector.detect("+55 (11) 0000 0000 9:30")).as(profile.name())
                    .containsExactly(new Detector.Hit("PHONE", 0, 18));
            assertThat(detector.detect("Phone: 000 000 0000 9:30")).as(profile.name())
                    .containsExactly(new Detector.Hit("PHONE", 7, 19));
            assertThat(detector.detect("(11) 0000 0000 9")).as(profile.name())
                    .containsExactly(new Detector.Hit("PHONE", 0, 16));
            assertThat(detector.detect("(11) 9 0000 0000 09:30")).as(profile.name())
                    .containsExactly(new Detector.Hit("PHONE", 0, 16));
        }
    }

    @Test
    void strictKeepsTheLeadingContactVerbOutsideAFullName() {
        var strict = DetectionProfile.STRICT.detector(text -> List.of());
        assertThat(strict.detect("Text Nina Vale at +1 212 555 0181")).containsExactly(
                new Detector.Hit("PERSON", 5, 14), new Detector.Hit("PHONE", 18, 33));
        assertThat(strict.detect("Call Nina Vale later")).containsExactly(new Detector.Hit("PERSON", 5, 14));
        assertThat(strict.detect("For Nina Vale")).containsExactly(new Detector.Hit("PERSON", 4, 13));
        assertThat(strict.detect("Leave Nina Vale here")).containsExactly(new Detector.Hit("PERSON", 6, 15));
        assertThat(strict.detect("Leave Nina")).containsExactly(new Detector.Hit("PERSON", 0, 10));
        assertThat(strict.detect("Text Nina")).containsExactly(new Detector.Hit("PERSON", 0, 9));
    }

    @Test
    void protectsLabeledReferencesWithoutTreatingEveryCodeAsAPersonalDocument() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        for (String cue : List.of("Reserva ", "Reserva da cliente pra ", "Vale-presente, ", "Lease for Nina Vale is ",
                "Troque a ordem de serviço da cliente para ", "Ordem de serviço, a ", "A reserva do grupo é a ",
                "Guia de autorização, número ", "A ordem de serviço da sala. É a ", "O documento corrigido é ",
                "O código de renovação passa a ser ", "Guia cancelada ", "Troque a guia pela ", "\"ordem\":\"",
                "Final chart number is ", "The form expired and we issued ", "Change the shipping label to ")) {
            assertThat(rules.detect(cue + "QF-82091")).containsExactly(
                    new Detector.Hit("DOCUMENT", cue.length(), cue.length() + 8));
        }
        for (String control : List.of("Release QF-82091 and product SKU-82910", "The order contains product AA-82910",
                "Reserva confirmada. Versão QF-82091", "The shipping label lists item QF-82091",
                "The chart contains product QF-82091", "We issued HTTP 503", "A guia descreve o produto QF-82091")) {
            assertThat(rules.detect(control)).as(control).isEmpty();
        }
    }

    @Test
    void recognizesAnExplicitCorrectionAfterTheDocumentLabel() {
        var rules = DetectionProfile.PERFORMANCE.detector(null);
        assertThat(rules.detect("License number should be D0000123")).containsExactly(
                new Detector.Hit("DRIVER_LICENSE", 25, 33));
        assertThat(rules.detect("Passaporte deveria ser AB000123")).containsExactly(
                new Detector.Hit("PASSPORT", 23, 31));
        assertThat(rules.detect("Product number should be D0000123")).isEmpty();
    }

    @Test
    void hybridProfilesNeverFallBackOnModelFailure() {
        for (var profile : List.of(DetectionProfile.STRICT, DetectionProfile.BALANCED)) {
            assertThatThrownBy(() -> profile.detector(null)).isInstanceOf(NullPointerException.class);
            Detector failure = text -> { throw new IllegalStateException(); };
            assertThatThrownBy(() -> profile.detector(failure).detect("ana@example.org"))
                    .isInstanceOf(IllegalStateException.class);
        }
    }
}

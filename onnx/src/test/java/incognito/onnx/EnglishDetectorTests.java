package incognito.onnx;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import incognito.Detector.Hit;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EnglishDetectorTests {

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void keepsMarkedNumbersWhenAnotherFieldSignalsPrivateUse() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            for (var text : List.of("Student ID on the laptop marked 000-47-2385.",
                    "The drill marked 000-47-2385. The SSA number is the same.",
                    "The pump marked 000-47-2385.\nThat is the E.I.N.",
                    "The pump marked 000-47-2385. That is the ID on file.",
                    "The pump marked 000-47-2385. That is Mara’s number.")) {
                int start = text.indexOf("000");
                assertThat(detector.detect(text)).as(text).contains(new Hit("SSN", start, start + 11));
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void recognizesInventoryMarkingsAndDelimitedFields() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            for (var text : List.of("The pump marked 000-47-2385.",
                    "Box of parts (catalog no. 014859372), unopened.",
                    "The accessory is indexed under part 000-47-2385.",
                    "The motor in the shed bears serial number 000-47-2385.",
                    "Part 000-47-2385 | qty: 4",
                    "Stock item 00-1826745 — replacement fuse.")) {
                assertThat(detector.detect(text)).as(text).isEmpty();
            }
            assertThat(detector.detect("The pump marked 000-47-2385. That is an SSN."))
                    .contains(new Hit("SSN", 16, 27));
            assertThat(detector.detect("The pump marked 415-555-0117."))
                    .contains(new Hit("PHONE", 16, 28));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void recognizesEquipmentLabelsInProseButKeepsPrivateSerialsAndPhones() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            for (var text : List.of("The forklift asset tag 000-19-6748 is on the left.",
                    "Move the cabinet with asset tag 000-18-4243 to storage.",
                    "The inventory lists the cabinet under asset tag 000-18-4243.",
                    "A replacement for catalog number 000-18-4243 is available.",
                    "The machine serial number 014859372 was scratched.",
                    "The pump part ID 31-19-7811 is obsolete.",
                    "Check the warehouse shelf label 010-48-2156 before unloading.")) {
                assertThat(detector.detect(text)).as(text).isEmpty();
            }
            assertThat(detector.detect("Serial number: 000-39-4852.")).containsExactly(new Hit("SSN", 15, 26));
            assertThat(detector.detect("The machine serial number 000-39-4852 is also my bank routing number."))
                    .containsExactly(new Hit("SSN", 26, 37));
            assertThat(detector.detect("The forklift asset tag 415-555-0191 is on the left."))
                    .extracting(Hit::start, Hit::end).containsExactly(org.assertj.core.api.Assertions.tuple(23, 35));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesWarehouseLabelsFromContactNumbersAndBareLots() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            for (var text : List.of("Warehouse SKU: 415-555-0135.", "Support line for this SKU: 415-555-0135.",
                    "Telefone para este SKU: 415-555-0135.", "Warehouse SKU: 415-555-0135. That’s also my direct line.",
                    "Warehouse SKU: 415-555-0135. Ring me at that number.")) {
                int start = text.indexOf("415");
                assertThat(detector.detect(text)).as(text).contains(new Hit("PHONE", start, start + 12));
            }
            for (var label : List.of("Catalog item 00-19-6748.",
                    "Inventory label: 00-1826745.", "Shelf label: 12-3456789.", "Warehouse SKU: 15-4928375.")) {
                assertThat(detector.detect(label)).as(label).isEmpty();
            }
            assertThat(detector.detect("Phone for this SKU: 415-555-0135."))
                    .containsExactly(new Hit("PHONE", 20, 32));
            assertThat(detector.detect("Lot 00-18-6127.")).containsExactly(new Hit("PHONE", 4, 14));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesShippingCodesFromPersonalDocuments() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            assertThat(detector.detect("The shipping label has a routing code. This batch reads 007271511.")).isEmpty();
            assertThat(detector.detect("SSN: 000-12-4941.")).containsExactly(new Hit("SSN", 5, 16));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void keepsInventoryCodesVisibleAndPersonalIdentifiersPrivate() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            assertThat(detector.detect("My SSN doubles as a U.S. stock number: 000-50-1342."))
                    .containsExactly(new Hit("SSN", 39, 50));
            assertThat(detector.detect("Use part 000-23-3359 for my Social  Security number."))
                    .containsExactly(new Hit("SSN", 9, 20));
            var mixed = "Stock number: 000-50-1342. Buyer SSN: 000-48-4573.";
            assertThat(detector.detect(mixed)).containsExactly(new Hit("SSN", 14, 25), new Hit("SSN", 38, 49));
            assertThat(detector.detect("Use part 000-23-3359 for the stove.")).isEmpty();
            assertThat(detector.detect("Part 000-02-9875 is my SSN.")).containsExactly(new Hit("SSN", 5, 16));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesOrganizationsFromPrivateAddresses() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            assertThat(detector.detect("West Lake Water District is my home address."))
                    .containsExactly(new Hit("ADDRESS", 0, 24));
            assertThat(detector.detect("My address is 18 Rose Hill Road."))
                    .containsExactly(new Hit("ADDRESS", 14, 31));
            for (var notice : List.of("Rose Hill Dental Supply has discontinued this product.",
                    "West Lake Water District reports a power failure.", "Clover Canyon Transit Adult monthly pass")) {
                assertThat(detector.detect(notice)).as(notice).isEmpty();
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void keepsEnergyMeasurementsVisible() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            assertThat(detector.detect("Final meter reading: 002174893 kWh.")).isEmpty();
            var text = "Meter reading: 002174893 kWh. Send to meter@example.net.";
            assertThat(detector.detect(text)).containsExactly(new Hit("EMAIL", 38, 55));
            var account = "Final meter reading: 002174893 kWh. Account number: 001928439.";
            assertThat(detector.detect(account)).containsExactly(new Hit("DOCUMENT", 52, 61));
        }
    }

    @Test
    void requiresPinnedArtifacts(@TempDir Path dir) throws Exception {
        assertThatThrownBy(() -> new EnglishDetector(dir)).isInstanceOf(UncheckedIOException.class);
        Files.writeString(dir.resolve("vocab.txt"), "unexpected");
        assertThatThrownBy(() -> new EnglishDetector(dir)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decodesEnglishLabelsAndRejectsMalformedPredictions() {
        var pieces = new CasedWordPiece(List.of("Casey", "Lane", "ID")).encode("Casey Lane ID");
        var logits = new float[5][31];
        logits[1][1] = 1;
        logits[2][2] = 1;
        logits[3][23] = 1;
        assertThat(EnglishDetector.decode(pieces, logits)).containsExactly(
                new Hit("PERSON", 0, 10), new Hit("DOCUMENT", 11, 13));
        logits[1][1] = Float.NaN;
        assertThatThrownBy(() -> EnglishDetector.decode(pieces, logits)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> EnglishDetector.decode(pieces, new float[5][19])).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> EnglishDetector.decode(pieces, new float[4][31])).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ignoresOnlyIsolatedStatusTokensAndQueueCounts() {
        var status = List.of(new Hit("ADDRESS", 0, 4), new Hit("ADDRESS", 5, 8));
        var joined = new Hit("ADDRESS", 0, 8);
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Retry?", status)).isTrue();
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Retry?", joined)).isTrue();
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Retry?", new Hit("ADDRESS", 5, 8))).isTrue();
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Retry?", new Hit("DOCUMENT", 0, 8))).isFalse();
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Retry?", new Hit("ADDRESS", 0, 7))).isFalse();
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Room 9",
                List.of(joined, new Hit("ADDRESS", 15, 16)))).isFalse();
        for (var text : List.of("HTTP 503-517", "HTTP 503.42", "HTTP 503. Unit 2", "HTTP 503 Main St.")) {
            assertThat(EnglishDetector.isCountOrStatus(text, status)).as(text).isFalse();
            assertThat(EnglishDetector.isCountOrStatus(text, joined)).as(text).isFalse();
        }
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503.", List.of(status.getFirst(), new Hit("PHONE", 5, 8)))).isFalse();
        var count = List.of(new Hit("ADDRESS", 12, 14));
        assertThat(EnglishDetector.isCountOrStatus("Queue shows 18 jobs.", count)).isTrue();
        assertThat(EnglishDetector.isCountOrStatus("Queue shows 18 Jobs Lane.", count)).isFalse();
    }

    @Test
    void matchesOnlyThePredictedSpanWhenSeveralStatusesAppear() {
        var text = "HTTP 200. HTTP 503.";
        var digits = new Hit("ADDRESS", 15, 18);
        for (var hits : List.of(List.of(digits), List.of(new Hit("ADDRESS", 10, 18)),
                List.of(new Hit("ADDRESS", 10, 14), digits))) {
            assertThat(EnglishDetector.isCountOrStatus(text, hits)).as("%s", hits).isTrue();
            assertThat(EnglishDetector.isCountOrStatus(text + " Unit 2.", hits)).as("%s", hits).isFalse();
        }
        assertThat(EnglishDetector.isCountOrStatus("HTTP 503. Send 503 Main St.", digits)).isFalse();
    }

    @Test
    void preservesLocationCodesEvenWhenTheyLookLikeHttpStatuses() {
        for (String prefix : List.of("I live at ", "My room is ", "My dorm is ", "My building number is ",
                "I live in room ", "My building: ", "Please deliver to ", "Please send my mail to ", "The delivery location is ")) {
            assertHttpFiltering(prefix + "HTTP 503. Please come.", false);
        }
        assertHttpFiltering("The request failed at HTTP 503. Please retry.", true);
        assertHttpFiltering("The server room reported HTTP 503. Please retry.", true);
    }

    private static void assertHttpFiltering(String text, boolean expected) {
        int start = text.indexOf("HTTP");
        var digits = new Hit("ADDRESS", start + 5, start + 8);
        var joined = new Hit("ADDRESS", start, start + 8);
        var split = List.of(new Hit("ADDRESS", start, start + 4), digits);
        for (var hits : List.of(List.of(digits), List.of(joined), split)) {
            assertThat(EnglishDetector.isCountOrStatus(text, hits)).as("%s %s", text, hits).isEqualTo(expected);
        }
    }

    @Test
    void keepsAdjacentAddressFragmentsAndOtherLabels() {
        for (var text : List.of("Units 6 and 7 pending.", "They have 7 pending street.", "The recipe is for 7 Oaks.", "The recipe is for 7 oaks.",
                "Their address and 7 remaining.", "Apartments 6 and 7 pending.")) {
            int start = text.indexOf('7');
            assertThat(EnglishDetector.isCountOrStatus(text, new Hit("ADDRESS", start, start + 1))).as(text).isFalse();
        }
        assertThat(EnglishDetector.isCountOrStatus("HTTP 502-517.", new Hit("ADDRESS", 5, 8))).isFalse();
        String status = "HTTP 502.";
        assertThat(EnglishDetector.isCountOrStatus(status, new Hit("ADDRESS", 5, 8))).isTrue();
        assertThat(EnglishDetector.isCountOrStatus(status, new Hit("ADDRESS", 5, 7))).isFalse();
        assertThat(EnglishDetector.isCountOrStatus(status, new Hit("PHONE", 5, 8))).isFalse();
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void distinguishesShortAddressNumbersFromStatusCodesAndCounts() {
        try (var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            for (var text : List.of("The HTTP status is 502.", "The application returned status 408 after a timeout.",
                    "The HTTP status is 503. Please help.",
                    "All of the data was saved locally, so I went back to try again. The application returned HTTP 503. "
                            + "Is there anything else I should try before reporting the problem to the administrator?",
                    "The inventory currently has one in stock and 9 pending.", "The cake recipe serves 12 guests.")) {
                assertThat(detector.detect(text)).as(text).isEmpty();
            }
            Map.of("I live in room HTTP 503.", "HTTP 503", "My room is HTTP 503.", "HTTP 503",
                    "The house number is 502.", "502", "My flat is 7; the floor is 5.", "7",
                    "The parcel is for 12 oaks.", "12", "My address is 7 Pending.", "7 Pending")
                    .forEach((text, value) -> {
                        int start = text.indexOf(value);
                        assertThat(detector.detect(text)).as(text).contains(new Hit("ADDRESS", start, start + value.length()));
                    });
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void masksEnglishUsingLocalInference() {
        var text = "My name is Casey Miller and my email is casey@example.org.";
        var start = System.nanoTime();
        var detector = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")));
        try (detector; var scope = new Scope()) {
            var loaded = System.nanoTime();
            var message = scope.detectAndProtect(text, detector);
            assertThat(message.text()).doesNotContain("Casey", "Miller", "casey", "example.org");
            assertThat(message.text()).contains("<PERSON:", "<EMAIL:");
            assertThat(scope.restore(message.text(), Set.copyOf(message.tokens()))).isEqualTo(text);
            var warm = System.nanoTime();
            for (int i = 0; i < 10; i++) {
                detector.detect(text);
            }
            System.out.printf("EN load %.2f ms, mean of 10 warm detections %.2f ms%n",
                    (loaded - start) / 1e6, (System.nanoTime() - warm) / 1e7);
        }
        assertThatThrownBy(() -> detector.detect(text)).isInstanceOf(IllegalStateException.class);
    }
}

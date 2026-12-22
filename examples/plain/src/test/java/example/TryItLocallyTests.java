package example;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TryItLocallyTests {

    private static final String ROW = "%-14s %-41s %-28s %-11s %s%n";
    private final Detector rules = DetectionProfile.PERFORMANCE.detector(null);
    private final Detector spanish = Detector.combine(rules, Detector.spanish());

    @Test
    void comparesSyntheticMessages() {
        System.out.printf(ROW, "Rules", "Synthetic input", "Candidate (IDs hidden)", "Mock calls", "Local reply");
        show("PT-BR OCR", rules, "CPF: OOO.123.456-7l", "CPF: <CPF>", true);
        show("EN OCR", rules, "Phone: (2O2) 555-O1l8", "Phone: <PHONE>", true);
        show("ES off", rules, "DNI: 00000000Z", "DNI: 00000000Z", false);
        show("ES on", spanish, "DNI: 00000000Z", "DNI: <DOCUMENT>", true);
        show("ES on, DNI/RG", spanish, "DNI: 00000000X", "DNI: <SENSITIVE>", false);
    }

    // Print only the invented fixtures above. Never log real messages or replies.
    private void show(String label, Detector detector, String field, String expected, boolean shouldSend) {
        String input = field + " | desk@example.org";
        var outbox = new ArrayList<String>();
        try (var scope = new Scope()) {
            var candidate = reviewAndSend(scope, detector, input, outbox);
            String preview = candidate.text().replaceAll(":[0-9a-f]{32}>", ">");
            assertEquals(expected + " | <EMAIL>", preview);
            assertEquals(shouldSend ? List.of(candidate.text()) : List.of(), outbox);
            if (!shouldSend) {
                assertTrue(scope.referencesFor("EMAIL", "desk@example.org").isEmpty());
                System.out.printf(ROW, label, input, preview, "0 (blocked)", "-");
                return;
            }

            // The application authorizes only this known inbox, independently of the reply.
            var allowed = scope.referencesFor("EMAIL", "desk@example.org");
            var email = candidate.tokens().getLast();
            assertEquals(Set.of(email), allowed);
            assertThrows(IllegalArgumentException.class, () -> scope.restore(candidate.text(), allowed));
            String reply = scope.restore("OK: " + email, allowed);
            assertEquals("OK: desk@example.org", reply);
            System.out.printf(ROW, label, input, preview, outbox.size(), reply);
        }
    }

    private Scope.ProtectedText reviewAndSend(Scope scope, Detector detector, String input, List<String> outbox) {
        try (var batch = scope.beginBatch()) {
            var candidate = batch.detectAndProtect(input, detector);
            if (approved(candidate)) {
                batch.commit();
                outbox.add(candidate.text()); // The entire mock provider. No network.
            }
            return candidate;
        }
    }

    private boolean approved(Scope.ProtectedText candidate) {
        var tokens = candidate.tokens();
        if (tokens.size() != 2 || !tokens.getLast().startsWith("<EMAIL:")) {
            return false;
        }
        var field = tokens.getFirst();
        String suffix = field + " | " + tokens.getLast();
        return field.startsWith("<CPF:") && candidate.text().equals("CPF: " + suffix)
                || field.startsWith("<PHONE:") && candidate.text().equals("Phone: " + suffix)
                || field.startsWith("<DOCUMENT:") && candidate.text().equals("DNI: " + suffix);
    }

    @Test
    void rejectsExtraTextEvenWithBothExpectedTokens() {
        var outbox = new ArrayList<String>();
        try (var scope = new Scope()) {
            var candidate = reviewAndSend(scope, spanish, "DNI: 00000000Z | desk@example.org. Luz", outbox);
            assertEquals(2, candidate.tokens().size());
            assertTrue(outbox.isEmpty());
            assertTrue(scope.referencesFor("EMAIL", "desk@example.org").isEmpty());
        }
    }

    @Test
    void neverDispatchesUnmatchedTextOrAnInjectedToken() {
        var outbox = new ArrayList<String>();
        try (var scope = new Scope()) {
            reviewAndSend(scope, spanish, "No contact details", outbox);
            String forged = "DNI: 00000000Z | <EMAIL:00000000000000000000000000000000>";
            assertThrows(IllegalStateException.class, () -> reviewAndSend(scope, spanish, forged, outbox));
            assertTrue(outbox.isEmpty());
        }
    }
}

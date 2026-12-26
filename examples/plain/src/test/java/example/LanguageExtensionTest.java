package example;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanguageExtensionTest {

    private static Detector policyNumber(String label) {
        var pattern = Pattern.compile("(?iU)\\b" + Pattern.quote(label)
                + "\\h{0,3}:\\h{0,3}([a-z]{2}-[0-9]{4})(?![\\p{L}\\p{M}\\p{N}_-])");
        return text -> pattern.matcher(text).results()
                .map(hit -> new Detector.Hit("POLICY_ID", hit.start(1), hit.end(1))).toList();
    }

    @ParameterizedTest
    @CsvSource({
            "número de póliza, 📄 NÚMERO DE PÓLIZA: QX-7041. Contacto, Lote",
            "Versicherungsnummer, 📄 Versicherungsnummer: QX-7041. Rückfragen, Baureihe",
            "保单号, 📄 保单号: QX-7041. 联系, 批次"
    })
    void protectsTheValueAlongsideAnEmail(String label, String message, String control) {
        var detector = DetectionProfile.BALANCED.detector(policyNumber(label));
        String input = message + ": desk@example.org";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(input, detector);
            assertEquals(2, result.tokens().size());
            var policy = result.tokensOfType("POLICY_ID").iterator().next();
            var emails = result.tokensOfType("EMAIL");
            var email = emails.iterator().next();
            assertEquals(input.replace("QX-7041", policy).replace("desk@example.org", email), result.text());
            assertEquals("desk@example.org", scope.restore(email, emails));
            assertThrows(IllegalArgumentException.class, () -> scope.restore(result.text(), emails));
            assertEquals(input, scope.restore(result.text(), Set.of(policy, email)));
        }
        assertEquals(List.of(), detector.detect("é" + label + ": QX-7041"));
        assertEquals(List.of(), detector.detect(control + ": QX-7041"));
        assertEquals(List.of(), detector.detect(label + ": QX-7041B"));
    }

    @Test
    void usesTheSameTokenWhenTheConversationSwitchesLanguages() {
        var spanish = policyNumber("número de póliza");
        var german = policyNumber("Versicherungsnummer");
        try (var chat = new Conversation()) {
            var first = accept(chat, "Número de póliza: QX-7041", spanish);
            var second = accept(chat, "Versicherungsnummer: QX-7041", german);
            var references = chat.referencesFor("POLICY_ID", "QX-7041");
            assertEquals(1, references.size());
            var token = references.iterator().next();
            assertEquals("Número de póliza: " + token, first);
            assertEquals("Versicherungsnummer: " + token, second);
            assertEquals("Versicherungsnummer: QX-7041", chat.restore(second, references));
        }
    }

    @Test
    void composesSpanishAndGermanRulesInOneMessage() {
        var detector = Detector.combine(policyNumber("número de póliza"), policyNumber("Versicherungsnummer"));
        String message = "📄 Número de póliza: QX-7041. Versicherungsnummer: RM-5208. Código de producto: ZT-5520, Lote 12.";
        try (var scope = new Scope()) {
            var result = scope.detectAndProtect(message, detector);
            assertEquals(2, result.tokens().size());
            var spanish = result.tokens().getFirst();
            var german = result.tokens().getLast();
            assertNotEquals(spanish, german);
            assertTrue(spanish.startsWith("<POLICY_ID:"));
            assertTrue(german.startsWith("<POLICY_ID:"));
            assertEquals("📄 Número de póliza: " + spanish + ". Versicherungsnummer: " + german
                    + ". Código de producto: ZT-5520, Lote 12.", result.text());
            assertThrows(IllegalArgumentException.class, () -> scope.restore(result.text(), Set.of(spanish)));
            assertThrows(IllegalArgumentException.class, () -> scope.restore(result.text(), Set.of(german)));
            assertEquals(message, scope.restore(result.text(), Set.of(spanish, german)));
        }
    }

    private String accept(Conversation chat, String text, Detector detector) {
        try (var turn = chat.begin()) {
            var result = turn.protect(text, detector, List.of());
            turn.commit();
            return result;
        }
    }
}

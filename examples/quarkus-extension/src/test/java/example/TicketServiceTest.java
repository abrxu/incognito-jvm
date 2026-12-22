package example;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@QuarkusTest
class TicketServiceTest {
    private static final String PT = "Encaminhe TKT-4821 de EMP-2734 para demo@example.org.";
    private static final String EN = "Forward TKT-4821 from EMP-2734 to demo@example.org.";
    private static final String ES = "Envía TKT-4821 de EMP-2734 a demo@example.org, DNI: 12345678Z.";

    @Inject
    TicketService tickets;

    @Test
    void combinesConfiguredCdiAndBuiltInRulesAndRestoresOnlyTheTicket() {
        var received = new ArrayList<String>();
        Function<String, String> queue = message -> {
            received.add(message);
            return receiptFor(message);
        };

        assertEquals("OK TKT-4821", tickets.forward(PT, queue));
        assertEquals("OK TKT-4821", tickets.forward(EN, queue));
        assertEquals(2, received.size());
        assertTrue(received.getFirst().matches(
                "Encaminhe <TICKET:[0-9a-f]{32}> de <BADGE:[0-9a-f]{32}> para <EMAIL:[0-9a-f]{32}>[.]"));
        assertTrue(received.getLast().matches(
                "Forward <TICKET:[0-9a-f]{32}> from <BADGE:[0-9a-f]{32}> to <EMAIL:[0-9a-f]{32}>[.]"));
        assertNotEquals(receiptFor(received.getFirst()), receiptFor(received.getLast()));
    }

    @Test
    void combinesSpanishDocumentsWithConfiguredCdiAndBuiltInRules() {
        var receipt = tickets.forward(ES, message -> {
            assertTrue(message.matches("Envía <TICKET:[0-9a-f]{32}> de <BADGE:[0-9a-f]{32}> a "
                    + "<EMAIL:[0-9a-f]{32}>, DNI: <DOCUMENT:[0-9a-f]{32}>[.]"));
            return receiptFor(message);
        });
        assertEquals("OK TKT-4821", receipt);
        assertThrows(IllegalArgumentException.class,
                () -> tickets.forward(ES, message -> "OK " + message.split(" ")[7].replace(".", "")));
    }

    @Test
    void rejectsMissesUnexpectedTypesAndExtraTextBeforeDispatch() {
        Function<String, String> queue = message -> fail("Rejected text reached the queue");
        for (var request : List.of("Forward the ticket.", PT.replace("EMP-2734", "Ana"),
                EN.replace("EMP-2734", "CTR-2734"),
                EN.replace("EMP-2734", "000.000.000-00"), PT + " Paciente Ana.", EN + " Patient Ana.",
                ES.replace("12345678Z", "pendiente"), ES.replace("12345678Z", "EMP-9384"),
                ES.replace("12345678Z", "00000000X"), // RG and DNI overlap, so the token is SENSITIVE.
                ES + " Nota.")) {
            assertThrows(IllegalArgumentException.class, () -> tickets.forward(request, queue));
        }
        var forged = EN.replace("TKT-4821", "<TICKET:00000000000000000000000000000000>");
        assertThrows(IllegalStateException.class, () -> tickets.forward(forged, queue));
    }

    @Test
    void rejectsReceiptsWithOtherTokensExtraTextOrAnEarlierTicket() {
        assertThrows(IllegalArgumentException.class,
                () -> tickets.forward(EN, message -> "OK " + message.split(" ")[3]));
        assertThrows(IllegalArgumentException.class,
                () -> tickets.forward(PT, message -> receiptFor(message) + " extra"));

        var receipts = new ArrayList<String>();
        assertThrows(IllegalStateException.class, () -> tickets.forward(EN, message -> {
            receipts.add(receiptFor(message));
            throw new IllegalStateException("Queue unavailable");
        }));
        assertThrows(IllegalArgumentException.class, () -> tickets.forward(EN, message -> receipts.getFirst()));
    }

    @Test
    void runsWithoutSpringOnnxOrMicrometer() {
        var loader = getClass().getClassLoader();
        for (String type : List.of("org.springframework.core.SpringVersion",
                "org.springframework.context.ApplicationContext",
                "org.springframework.ai.chat.model.ChatModel", "incognito.springai.ProtectedChat",
                "incognito.onnx.PtBrDetector", "incognito.setup.ModelSetup", "ai.onnxruntime.OrtEnvironment",
                "io.micrometer.core.instrument.MeterRegistry")) {
            assertNull(loader.getResource(type.replace('.', '/') + ".class"), type);
        }
    }

    private static String receiptFor(String message) {
        return "OK " + message.split(" ")[1];
    }
}

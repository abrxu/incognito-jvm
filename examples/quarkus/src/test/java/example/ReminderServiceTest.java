package example;

import java.util.ArrayList;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class ReminderServiceTest {

    @Inject
    ReminderService reminders;

    @Test
    void sendsAFreshEmailTokenForEachReviewedRequest() {
        var received = new ArrayList<String>();
        reminders.send("Send to demo@example.org.", received::add);
        reminders.send("Send to demo@example.org.", received::add);
        assertEquals(2, received.size());
        assertTrue(received.stream().allMatch(text -> text.matches("Send to <EMAIL:[0-9a-f]{32}>[.]")));
        assertNotEquals(received.getFirst(), received.getLast());
    }

    @Test
    void rejectsMissesOtherTypesAndExtraTextBeforeDispatch() {
        var received = new ArrayList<String>();
        assertThrows(IllegalArgumentException.class, () -> reminders.send("Send to Ana.", received::add));
        assertThrows(IllegalArgumentException.class, () -> reminders.send("Send to 000.000.000-00.", received::add));
        assertThrows(IllegalArgumentException.class,
                () -> reminders.send("Send to demo@example.org. Patient Ana.", received::add));
        assertTrue(received.isEmpty());
    }

    @Test
    void runsWithoutSpringOrOnnxRuntime() {
        var loader = getClass().getClassLoader();
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("org.springframework.context.ApplicationContext"));
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("ai.onnxruntime.OrtEnvironment"));
    }
}

package example;

import java.util.List;
import java.util.Set;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlainConsumerTest {

    private final Detector rules = DetectionProfile.PERFORMANCE.detector(null);

    @Test
    void handlesSharedInsuranceClaimsWithoutSpring() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("org.springframework.boot.SpringApplication"));
        try (var chat = new Conversation(100, 1024)) {
            var first = accept(chat, "Alex Silva", IdentityBinding.person(0, 10, "a"));
            var second = accept(chat, "Alex Silva", IdentityBinding.person(0, 10, "b"));
            var pending = accept(chat, "Alex");
            assertEquals(Set.of(first, second), chat.snapshot().mentions().get(pending).candidates());
            var shared = accept(chat, "AB_1000",
                    IdentityBinding.attribute("CLAIM_ID", 0, 7, "a", "FILES"),
                    IdentityBinding.attribute("CLAIM_ID", 0, 7, "b", "FILES"));
            String previous = shared;
            for (int i = 4; i < 100; i++) {
                String code = "AB_" + (1000 + i);
                var correction = IdentityBinding.replacing("CLAIM_ID", 0, code.length(), "a", "FILES", previous);
                var current = accept(chat, code, correction);
                assertEquals(code, chat.restore(current, Set.of(current)));
                assertEquals(Set.of(new Scope.Edge(first, "FILES", current), new Scope.Edge(second, "FILES", shared)),
                        chat.snapshot().edges());
                previous = current;
            }
            assertEquals(100, chat.history().size());
            assertThrows(IllegalStateException.class, chat::begin);
        }
    }

    private String accept(Conversation chat, String text, IdentityBinding... bindings) {
        try (var turn = chat.begin()) {
            var candidate = turn.protect(text, rules, List.of(bindings));
            assertTrue(candidate.matches("<[A-Z_]+:[0-9a-f]{32}>"));
            turn.commit();
            return candidate;
        }
    }
}

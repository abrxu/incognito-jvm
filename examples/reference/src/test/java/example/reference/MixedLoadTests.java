package example.reference;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.onnx.EnglishDetector;
import incognito.onnx.PtBrDetector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MixedLoadTests {

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void acceptsEveryTurnWithBothModels() throws IOException {
        try (var pt = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")));
                var en = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            checkEveryTurn("pt", pt);
            checkEveryTurn("en", en);
        }
    }

    private static void checkEveryTurn(String language, Detector model) throws IOException {
        var inputs = MixedLoad.read(Path.of("src/test/resources/mixed", language + ".txt"));
        assertEquals(21, inputs.size(), language);
        var lane = new MixedLoad.Lane(language, inputs, DetectionProfile.BALANCED.detector(model));
        // Reverse the call/stream order so every turn must pass both ways.
        for (int pass = 0; pass < 2; pass++) {
            for (int start = 0; start < inputs.size(); start += 3) {
                try (var chat = new Conversation(3, 128)) {
                    for (int i = start; i < start + 3; i++) {
                        boolean stream = (pass + i) % 2 == 0;
                        assertTrue(lane.exchange(chat, inputs.get(i), stream), language + " line " + (i + 1));
                    }
                }
            }
        }
    }

    @Test
    void checksBothLanguagesWithoutWeights() throws IOException {
        for (String language : List.of("pt", "en")) {
            var inputs = MixedLoad.read(Path.of("src/test/resources/mixed", language + ".txt"));
            assertEquals(21, inputs.size());
            var lane = new MixedLoad.Lane(language, inputs, Detector.baseline());
            lane.warmUp();
            int approved = 0;
            for (int start = 0; start < inputs.size(); start += 3) {
                try (var chat = new Conversation()) {
                    for (int i = start; i < start + 3; i++) {
                        if (lane.exchange(chat, inputs.get(i), false)) {
                            approved++;
                        }
                    }
                }
            }
            assertTrue(approved > 0 && approved < inputs.size());
        }
    }

    @Test
    void aMissedNameBlocksDispatchBetweenTwoCommittedTurns() {
        var first = MixedLoad.Input.parse("Send to ⟦EMAIL:first@example.org⟧.");
        var incomplete = MixedLoad.Input.parse("Ask ⟦PERSON:Alex⟧ at ⟦EMAIL:new@example.org⟧.");
        var correction = MixedLoad.Input.parse("Use ⟦EMAIL:last@example.org⟧ instead.");
        var lane = new MixedLoad.Lane("en", List.of(first, incomplete, correction), Detector.baseline());
        try (var chat = new Conversation()) {
            assertTrue(lane.exchange(chat, first, false));
            var before = chat.history();
            assertFalse(lane.exchange(chat, incomplete, true));
            assertEquals(before, chat.history());
            assertTrue(chat.referencesFor("EMAIL", "new@example.org").isEmpty());
            assertTrue(lane.exchange(chat, correction, true));
            assertEquals(2, chat.history().size());
        }
    }

    @Test
    void aWrongTypeOrAnInvalidFixtureFailsClosed() {
        var input = MixedLoad.Input.parse("Para ⟦EMAIL:desk@example.org⟧.");
        var wrong = Detector.pattern("PERSON", Pattern.compile("desk@example[.]org"));
        var lane = new MixedLoad.Lane("pt", List.of(input), wrong);
        try (var chat = new Conversation()) {
            assertFalse(lane.exchange(chat, input, false));
            assertTrue(chat.history().isEmpty());
        }
        assertFalse(MixedLoad.LocalModel.matchesTemplate("Para <EMAIL>.", input.template()));
        assertThrows(IllegalArgumentException.class, () -> MixedLoad.Input.parse("⟦EMAIL:broken"));
        assertThrows(IllegalArgumentException.class, () -> MixedLoad.Input.parse("⟦EMAIL:a@example.org⟧ <EMAIL>"));
    }
}

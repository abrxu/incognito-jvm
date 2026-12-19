package incognito.onnx;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationSemanticTests {

    private static final String DIGITS = "11900000000";

    @Test
    void rulesSeparatePhoneAndCpfAcrossTurns() {
        verifyTypedReferences(DetectionProfile.PERFORMANCE.detector(null));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseProfilesSeparatePhoneAndCpfAcrossTurns() {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            verifyTypedReferences(DetectionProfile.BALANCED.detector(model));
            verifyTypedReferences(DetectionProfile.STRICT.detector(model));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseRepeatRetainsTheSharedDocument() {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            verifySharedDocument(DetectionProfile.BALANCED.detector(model), "O número do arquivo é ", "AX22991", "Era ");
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishRepeatRetainsTheSharedDocument() {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            verifySharedDocument(DetectionProfile.BALANCED.detector(model), "The booking code is ", "ABC001", "Back to ");
        }
    }

    private static void verifySharedDocument(Detector detector, String prefix, String value, String followUp) {
        try (var chat = new Conversation()) {
            commit(chat, detector, "Ana", IdentityBinding.person(0, 3, "a"));
            commit(chat, detector, "Ana", IdentityBinding.person(0, 3, "b"));
            int start = prefix.length();
            int end = start + value.length();
            var original = commit(chat, detector, prefix + value + ".",
                    IdentityBinding.attribute("DOCUMENT", start, end, "a", "USES"),
                    IdentityBinding.attribute("DOCUMENT", start, end, "b", "USES"));
            var token = chat.referencesFor("DOCUMENT", value).iterator().next();
            assertThat(original).isEqualTo(prefix + token + ".");
            var trusted = chat.snapshot();
            assertThat(trusted.edges()).containsExactlyInAnyOrder(
                    new Scope.Edge(chat.personToken("a"), "USES", token),
                    new Scope.Edge(chat.personToken("b"), "USES", token));
            String repeat = followUp + value + ".";
            assertThat(detector.detect(repeat)).isEmpty();
            assertThat(commit(chat, detector, repeat)).isEqualTo(followUp + token + ".");
            assertThat(chat.snapshot()).isEqualTo(trusted);
        }
    }

    private static void verifyTypedReferences(Detector detector) {
        try (var chat = new Conversation()) {
            commit(chat, detector, "Lia Vaz; Rui Lua",
                    IdentityBinding.person(0, 7, "a"), IdentityBinding.person(9, 16, "b"));
            var phone = commit(chat, detector, DIGITS,
                    IdentityBinding.attribute("PHONE", 0, DIGITS.length(), "a", "CONTACT"));
            var cpf = commit(chat, detector, DIGITS,
                    IdentityBinding.attribute("CPF", 0, DIGITS.length(), "b", "IDENTIFIER"));
            var trusted = chat.snapshot();
            assertThat(trusted.edges()).containsExactlyInAnyOrder(
                    new Scope.Edge(chat.personToken("a"), "CONTACT", phone),
                    new Scope.Edge(chat.personToken("b"), "IDENTIFIER", cpf));

            assertThat(commit(chat, detector, DIGITS)).matches("<SENSITIVE:[a-f0-9]{32}>");
            var message = "Telefone: " + DIGITS + " e CPF: " + DIGITS + ".";
            var output = commit(chat, detector, message);
            assertThat(output).isEqualTo("Telefone: " + phone + " e CPF: " + cpf + ".");
            assertThat(commit(chat, detector, "Meu celular é " + DIGITS + ".")).isEqualTo("Meu celular é " + phone + ".");
            assertThat(chat.snapshot()).isEqualTo(trusted);
            assertThat(chat.referencesFor("PHONE", DIGITS)).containsExactly(phone);
            assertThat(chat.referencesFor("CPF", DIGITS)).containsExactly(cpf);
            assertThatThrownBy(() -> chat.restore(output, Set.of(phone))).isInstanceOf(IllegalArgumentException.class);
            assertThat(chat.restore(output, Set.of(phone, cpf))).isEqualTo(message);

            var formattedPhone = "00 90000 0012";
            var formattedCpf = "009.000.000-12";
            commit(chat, detector, formattedPhone,
                    IdentityBinding.attribute("PHONE", 0, formattedPhone.length(), "a", "CONTACT"));
            commit(chat, detector, formattedCpf,
                    IdentityBinding.attribute("CPF", 0, formattedCpf.length(), "b", "IDENTIFIER"));
            var formatted = chat.snapshot();
            assertThat(commit(chat, detector, "CPF: " + formattedPhone)).matches("CPF: <SENSITIVE:[a-f0-9]{32}>");
            assertThat(commit(chat, detector, "Telefone: " + formattedCpf)).matches("Telefone: <SENSITIVE:[a-f0-9]{32}>");
            assertThat(chat.snapshot()).isEqualTo(formatted);
        }
    }

    private static String commit(Conversation chat, Detector detector, String text, IdentityBinding... bindings) {
        try (var turn = chat.begin()) {
            String output = turn.protect(text, detector, List.of(bindings));
            turn.commit();
            return output;
        }
    }
}

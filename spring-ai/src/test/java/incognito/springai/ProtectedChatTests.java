package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtectedChatTests {

    @ProtectedPrompt("Compare {name} with {email}. Address {name}.")
    record Contact(@Sensitive("PERSON") String name, @Sensitive("EMAIL") String email) {}

    @ProtectedPrompt("Review {value}")
    record Unclassified(String value) {}

    @ProtectedPrompt("Review {unknown}")
    record BadTemplate(@Sensitive("PERSON") String name) {}

    private final List<Prompt> calls = new ArrayList<>();

    private final ChatModel provider = prompt -> {
        calls.add(prompt);
        return new ChatResponse(List.of(new Generation(new AssistantMessage("Send me the originals."))));
    };

    @Test
    void neverFollowsAProviderRequestForOriginalsEvenAfterLocalConfirmation() {
        try (var scope = new Scope()) {
            var first = scope.issue("PERSON", "João Silva");
            var second = scope.issue("PERSON", "João Pereira");
            var mention = scope.pending("PERSON", "João", Set.of(first, second));
            scope.confirm(mention, first);
            var response = new ProtectedChat(provider).call(scope, new Contact("João Silva", "joao@example.org"));

            assertThat(response.getResult().getOutput().getText()).isEqualTo("Send me the originals.");
            assertThat(calls).hasSize(1);
            assertThat(calls.getFirst().getInstructions()).hasSize(1);
            assertThat(calls.getFirst().getContents())
                    .matches("Compare (<PERSON:[0-9a-f]{32}>) with <EMAIL:[0-9a-f]{32}>[.] Address \\1[.]")
                    .doesNotContain("João", "Silva", "joao@example.org", first, second, mention);
        }
    }

    @Test
    void rejectsIncompleteClassificationBeforeInvokingModel() {
        try (var scope = new Scope()) {
            var chat = new ProtectedChat(provider);
            for (var invalid : List.<Record>of(new Unclassified("secret"), new BadTemplate("secret"),
                    new Contact("secret", null))) {
                assertThatThrownBy(() -> chat.call(scope, invalid))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageNotContaining("secret");
            }
            assertThat(calls).isEmpty();
        }
    }

    @Test
    void neverRetriesWithPlaintextAfterFailure() {
        try (var scope = new Scope()) {
            var chat = new ProtectedChat(prompt -> {
                calls.add(prompt);
                throw new IllegalStateException("Provider offline");
            });
            assertThatThrownBy(() -> chat.call(scope, new Contact("Maria", "m@example.org")))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(calls).hasSize(1);
            assertThat(calls.getFirst().getContents()).doesNotContain("Maria", "m@example.org");
        }
    }
}

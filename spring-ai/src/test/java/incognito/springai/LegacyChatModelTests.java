package incognito.springai;

import java.util.List;

import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyChatModelTests {

    @ProtectedPrompt("Check {name}.")
    record Request(@Sensitive("PERSON") String name) {}

    private static class LegacyModel implements ChatModel {
        private Prompt dispatched;

        @Override
        @SuppressWarnings("removal")
        public ChatOptions getDefaultOptions() {
            throw new AssertionError("Never read legacy defaults");
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            dispatched = prompt;
            return new ChatResponse(List.of());
        }
    }

    @Test
    void rejectsLegacyOnlyDefaultsWhenWrappingTheModel() {
        var legacy = new LegacyModel();
        assertThatThrownBy(() -> new ProtectedChat(legacy))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("getOptions()");
        assertThatThrownBy(() -> new ProtectedTools(legacy))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("getOptions()");
        assertThatThrownBy(() -> IncognitoAdvisor.builder(legacy, Detector.baseline(), text -> true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("getOptions()");
        assertThat(legacy.dispatched).isNull();
    }

    @Test
    void acceptsSimpleModelsAndMigratedModelsThatRetainTheLegacyMethod() {
        var answer = new ChatResponse(List.of());
        ChatModel plain = prompt -> answer;
        LegacyModel migrated = new LegacyModel() {
            @Override
            public ToolCallingChatOptions getOptions() {
                return ToolCallingChatOptions.builder().model("migrated").build();
            }
        };
        var request = new Request("Alice");
        try (var scope = new Scope()) {
            assertThat(new ProtectedChat(plain).call(scope, request)).isSameAs(answer);
            new ProtectedChat(migrated).call(scope, request);
        }
        assertThat(migrated.dispatched.getOptions().getModel()).isEqualTo("migrated");
    }
}

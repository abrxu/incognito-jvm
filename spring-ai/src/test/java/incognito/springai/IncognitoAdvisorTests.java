package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.Detector;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.util.MimeTypeUtils;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncognitoAdvisorTests {

    private final List<Prompt> requests = new ArrayList<>();

    private final ChatModel model = new ChatModel() {
        @Override
        public OpenAiChatOptions getOptions() {
            return OpenAiChatOptions.builder().build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            requests.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }
    };

    private ChatClient client(DispatchReview review) {
        return IncognitoAdvisor.builder(model, Detector.baseline(), review).build();
    }

    @Test
    void routesOnlyReviewedTextAndDisablesToolExecution() {
        var approved = new ArrayList<String>();
        var chat = client(approved::add);
        assertThat(chat.prompt().user("Contact t@example.org").call().content()).isEqualTo("ok");
        assertThat(requests).singleElement().satisfies(prompt -> {
            assertThat(prompt.getContents()).matches("Contact <EMAIL:[0-9a-f]{32}>");
            assertThat(approved).containsExactly(prompt.getContents());
            assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolContext()).isNullOrEmpty();
        });
    }

    @Test
    void reviewsEachStreamBeforeDispatchAndDoesNotReuseTokens() {
        var reviewCount = new AtomicInteger();
        var chat = client(candidate -> reviewCount.incrementAndGet() > 0);
        var response = chat.prompt().user("a@example.org").stream().content();
        assertThat(requests).isEmpty();
        assertThat(response.blockLast()).isEqualTo("ok");
        chat.prompt().user("a@example.org").stream().content().blockLast();
        assertThat(reviewCount).hasValue(2);
        assertThat(requests).extracting(Prompt::getContents).doesNotHaveDuplicates()
                .allMatch(text -> text.matches("<EMAIL:[0-9a-f]{32}>"));
    }

    @Test
    void refusesNoHitsRejectedOrThrowingReviews() {
        assertThatThrownBy(() -> client(text -> true).prompt().user("undetected").call().content())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> client(text -> false).prompt().user("a@example.org").stream().content().blockLast())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> client(text -> { throw new IllegalArgumentException(text); })
                .prompt().user("secret a@example.org").call().content())
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("secret");
        assertThat(requests).isEmpty();
    }

    @Test
    void rejectsExtraInstructionsMediaToolsAndAdvisors() {
        var chat = client(text -> true);
        String text = "a@example.org";
        assertThatThrownBy(() -> chat.prompt().system("extra").user(text).call().content())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chat.prompt().user(spec -> spec.text(text)
                .media(MimeTypeUtils.IMAGE_PNG, new org.springframework.core.io.ByteArrayResource(new byte[]{1}))).call().content())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chat.prompt().user(text).advisors(new SimpleLoggerAdvisor()).call().content())
                .isInstanceOf(IllegalStateException.class);
        var options = ToolCallingChatOptions.builder().toolContext("key", "private");
        assertThatThrownBy(() -> chat.prompt().user(text).options(options).call().content())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chat.prompt().user(text).options(OpenAiChatOptions.builder()
                .toolChoice("auto")).call().content()).isInstanceOf(IllegalStateException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void rebuildsMessagesWithoutMetadataAndRejectsDynamicSystemText() {
        var client = IncognitoAdvisor.builder(model, Detector.baseline(),
                text -> text.matches("<EMAIL:[0-9a-f]{32}>"), "Write.").build();
        var system = SystemMessage.builder().text("Write.").metadata(Map.of("trace", "private")).build();
        var user = UserMessage.builder().text("a@example.org").metadata(Map.of("trace", "private")).build();
        assertThatThrownBy(() -> client.prompt().system("Write. private").user("a@example.org").stream().content().blockLast())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> IncognitoAdvisor.builder(model, Detector.baseline(), text -> false, " ").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(client.prompt().messages(system, user).stream().content().blockLast()).isEqualTo("ok");
        assertThat(requests).singleElement().satisfies(prompt -> {
            assertThat(prompt.getInstructions()).hasSize(2).allSatisfy(message ->
                    assertThat(message.getMetadata()).doesNotContainKey("trace"));
            assertThat(prompt.getSystemMessage().getText()).isEqualTo("Write.");
            assertThat(prompt.getUserMessage().getText()).matches("<EMAIL:[0-9a-f]{32}>");
        });
    }
}

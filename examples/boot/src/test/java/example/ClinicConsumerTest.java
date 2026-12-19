package example;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import incognito.Conversation;
import incognito.ConversationStore;
import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootApplication
class ClinicConsumerTest {

    @Bean
    DispatchReview dispatchReview() {
        return text -> text.matches("(?:Envie para |Send to )<EMAIL:[0-9a-f]{32}>[.]");
    }

    @Bean
    LocalModel localModel() {
        return new LocalModel();
    }

    @Test
    void usesTheGuardedBuilderForCallsAndStreams() {
        try (var boot = SpringApplication.run(ClinicConsumerTest.class)) {
            var client = boot.getBean(ChatClient.Builder.class).build();
            var model = boot.getBean(LocalModel.class);
            var store = boot.getBean(ConversationStore.class);
            var chat = store.get("clinic-user", "appointment");
            for (int i = 0; i < 100; i++) {
                if (i == 50) {
                    verifyRejection(client, chat, model);
                }
                String prefix = i % 2 == 0 ? "Envie para " : "Send to ";
                var request = client.prompt().user(prefix + "demo@example.org.")
                        .advisors(IncognitoAdvisor.withHistory(chat, 1));
                String answer = i % 2 == 0 ? request.call().content()
                        : request.stream().content().blockLast(Duration.ofSeconds(10));
                assertEquals("OK", answer);
                assertEquals(chat.history().subList(Math.max(0, i - 1), i + 1), model.received.getLast());
            }
            assertEquals(1, chat.referencesFor("EMAIL", "demo@example.org").size());
            assertTrue(model.received.stream().flatMap(List::stream).allMatch(dispatchReview()::approve));
            assertEquals(100, model.received.size());
            assertTrue(store.remove("clinic-user", "appointment", chat));
        }
    }

    private static void verifyRejection(ChatClient client, Conversation chat, LocalModel model) {
        var history = chat.history();
        var failure = assertThrows(DispatchRejectedException.class, () -> client.prompt()
                .user("Send to blocked@example.org. Extra detail")
                .advisors(IncognitoAdvisor.withHistory(chat, 1))
                .call().content());
        assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, failure.reason());
        assertEquals(history, chat.history());
        assertTrue(chat.referencesFor("EMAIL", "blocked@example.org").isEmpty());
        assertEquals(history.size(), model.received.size());
    }

    static class LocalModel implements ChatModel {
        final List<List<String>> received = new CopyOnWriteArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            received.add(prompt.getInstructions().stream().map(Message::getText).toList());
            var stop = ChatGenerationMetadata.builder().finishReason("STOP").build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("OK"), stop)));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.defer(() -> Flux.just(call(prompt)));
        }
    }
}

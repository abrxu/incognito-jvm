package example;

import java.util.ArrayList;
import java.util.List;

import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootApplication
class ReceiptClientTest {

    @Bean
    DispatchReview receiptReview() {
        return text -> text.matches("Envie para <EMAIL:[0-9a-f]{32}>[.]");
    }

    @Bean
    RecordingModel recordingModel() {
        return new RecordingModel();
    }

    @Test
    void onlyApprovedPseudonymizedMessagesReachTheModel() {
        try (var app = SpringApplication.run(ReceiptClientTest.class)) {
            var client = app.getBean(ChatClient.Builder.class).build();
            var received = app.getBean(RecordingModel.class).received;
            var request = "Envie para recibo@example.org.";

            var failure = assertThrows(DispatchRejectedException.class,
                    () -> client.prompt().user(request + " Detalhes extras.").call().content());
            assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, failure.reason());
            assertTrue(received.isEmpty());

            assertEquals("OK", client.prompt().user(request).call().content());
            assertEquals(1, received.size());
            var messages = received.getFirst().getInstructions();
            assertEquals(1, messages.size());
            assertTrue(messages.getFirst().getText().matches("Envie para <EMAIL:[0-9a-f]{32}>[.]"));
        }
    }

    static class RecordingModel implements ChatModel {

        final List<Prompt> received = new ArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            received.add(prompt);
            var stop = ChatGenerationMetadata.builder().finishReason("STOP").build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("OK"), stop)));
        }
    }
}

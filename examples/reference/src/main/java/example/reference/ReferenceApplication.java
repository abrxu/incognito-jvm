package example.reference;

import java.util.List;
import java.util.regex.Pattern;

import incognito.springai.DispatchReview;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import reactor.core.publisher.Flux;

@SpringBootApplication
public class ReferenceApplication {

    private static final Pattern EMAIL_TOKEN = Pattern.compile("<EMAIL:[0-9a-f]{32}>");

    public static void main(String[] args) {
        SpringApplication.run(ReferenceApplication.class, args);
    }

    @Bean
    @Profile("!messages")
    DispatchReview review() {
        return candidate -> EMAIL_TOKEN.matcher(candidate).matches();
    }

    @Bean
    @Profile("!messages")
    ChatModel localModel(MeterRegistry registry) {
        return new LocalModel(registry.counter("reference.model.dispatches"));
    }

    private record LocalModel(Counter dispatches) implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            accept(prompt);
            return response("OK");
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            accept(prompt);
            return Flux.just(response("O"), response("K"));
        }

        private void accept(Prompt prompt) {
            dispatches.increment();
            var messages = prompt.getInstructions();
            if (messages.size() != 1 || !(messages.getFirst() instanceof UserMessage user)
                    || !EMAIL_TOKEN.matcher(user.getText()).matches()) {
                throw new IllegalStateException("Expected one protected email");
            }
        }

        private static ChatResponse response(String text) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        }
    }
}

package example.reference;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import incognito.springai.DispatchReview;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import reactor.core.publisher.Flux;

@Configuration(proxyBeanMethods = false)
@Profile("messages")
class MessageWorkloadConfiguration {

    @Bean
    MessageTemplates messageTemplates(@Value("${reference.messages.fixture}") Path fixture) throws IOException {
        return MessageTemplates.read(fixture);
    }

    @Bean
    DispatchReview review(MessageTemplates templates) {
        return templates::approves;
    }

    @Bean
    ChatModel localModel(MeterRegistry registry, MessageTemplates templates) {
        return new TemplateModel(registry.counter("reference.model.dispatches"), templates);
    }

    private record TemplateModel(Counter dispatches, MessageTemplates templates) implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            return response("OK" + suffix(accept(prompt)));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(response("O"), response("K" + suffix(accept(prompt))));
        }

        private int accept(Prompt prompt) {
            dispatches.increment();
            var messages = prompt.getInstructions();
            if (messages.size() != 1 || !(messages.getFirst() instanceof UserMessage user)) {
                throw new IllegalStateException("Expected one protected message");
            }
            if (templates.isEmailToken(user.getText())) {
                return 0;
            }
            int line = templates.line(user.getText());
            if (line == 0) {
                throw new IllegalStateException("Expected the protected template of a fixture");
            }
            return line;
        }

        private static String suffix(int line) {
            return line == 0 ? "" : ":" + line;
        }

        private static ChatResponse response(String text) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        }
    }
}

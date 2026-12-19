package incognito.springai;

import java.util.Objects;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;

final class DedicatedChatModel implements ChatModel {

    private static final Class<?> CHAT_OPTIONS = ChatOptions.builder().build().getClass();
    private static final Class<?> TOOL_OPTIONS = ToolCallingChatOptions.builder().build().getClass();

    private final ChatModel delegate;

    private DedicatedChatModel(ChatModel delegate) {
        this.delegate = Objects.requireNonNull(delegate);
    }

    static DedicatedChatModel wrap(ChatModel model) {
        return model instanceof DedicatedChatModel dedicated ? dedicated : new DedicatedChatModel(model);
    }

    @Override
    public ChatOptions getDefaultOptions() {
        var defaults = delegate.getDefaultOptions();
        if (!supported(defaults)) {
            throw new IllegalStateException("Unsupported model defaults");
        }
        return defaults;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        getDefaultOptions();
        return delegate.call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.defer(() -> {
            getDefaultOptions();
            return delegate.stream(prompt);
        });
    }

    static boolean supported(ChatOptions options) {
        if (options == null || options.getClass() == CHAT_OPTIONS) {
            return true;
        }
        if (!(options instanceof ToolCallingChatOptions tools) || !tools.getToolNames().isEmpty()
                || !tools.getToolCallbacks().isEmpty() || !tools.getToolContext().isEmpty()
                || Boolean.TRUE.equals(tools.getInternalToolExecutionEnabled())) {
            return false;
        }
        if (options.getClass() == TOOL_OPTIONS) {
            return true;
        }
        return options.getClass().getName().equals("org.springframework.ai.openai.OpenAiChatOptions")
                && OpenAiSupport.supported(options);
    }

    private static final class OpenAiSupport {

        private static boolean supported(ChatOptions options) {
            var openAi = (org.springframework.ai.openai.OpenAiChatOptions) options;
            return (openAi.getTools() == null || openAi.getTools().isEmpty())
                    && openAi.getToolChoice() == null && openAi.getResponseFormat() == null
                    && openAi.getUser() == null && openAi.getWebSearchOptions() == null
                    && openAi.getPromptCacheKey() == null && openAi.getSafetyIdentifier() == null
                    && !Boolean.TRUE.equals(openAi.getStore())
                    && (openAi.getN() == null || openAi.getN() == 1)
                    && (openAi.getExtraBody() == null || openAi.getExtraBody().isEmpty())
                    && (openAi.getHttpHeaders() == null || openAi.getHttpHeaders().isEmpty())
                    && (openAi.getMetadata() == null || openAi.getMetadata().isEmpty());
        }
    }
}

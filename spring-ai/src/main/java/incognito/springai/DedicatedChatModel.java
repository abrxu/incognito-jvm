package incognito.springai;

import java.util.Objects;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.util.ClassUtils;
import reactor.core.publisher.Flux;

final class DedicatedChatModel implements ChatModel {

    private static final Class<?> CHAT_OPTIONS = ChatOptions.builder().build().getClass();
    private static final Class<?> TOOL_OPTIONS = ToolCallingChatOptions.builder().build().getClass();

    private final ChatModel delegate;

    private DedicatedChatModel(ChatModel delegate) {
        this.delegate = Objects.requireNonNull(delegate);
        if (hasOnlyLegacyDefaults(delegate.getClass())) {
            throw new IllegalStateException("Expose model defaults through ChatModel.getOptions()");
        }
    }

    private static boolean hasOnlyLegacyDefaults(Class<?> type) {
        // Spring AI 2's inherited getOptions() returns empty settings even when
        // an older adapter overrides getDefaultOptions(). Inspect signatures only.
        if (ClassUtils.getMethod(type, "getOptions").getDeclaringClass() != ChatModel.class) {
            return false;
        }
        var legacy = ClassUtils.getMethodIfAvailable(type, "getDefaultOptions");
        return legacy != null && legacy.getDeclaringClass() != ChatModel.class
                && ChatOptions.class.isAssignableFrom(legacy.getReturnType());
    }

    static DedicatedChatModel wrap(ChatModel model) {
        return model instanceof DedicatedChatModel dedicated ? dedicated : new DedicatedChatModel(model);
    }

    @Override
    public ToolCallingChatOptions getOptions() {
        var defaults = delegate.getOptions();
        if (!supported(defaults)) {
            throw new IllegalStateException("Unsupported model defaults");
        }
        if (defaults instanceof ToolCallingChatOptions tools) {
            return tools;
        }
        // A plain builder would silently discard caller-supplied callbacks
        // before the advisor could reject them. Keep the validated settings.
        var options = ToolCallingChatOptions.builder();
        if (defaults != null) {
            options.combineWith(defaults.mutate());
        }
        return options.build();
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        return delegate.call(forProvider(prompt));
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.defer(() -> delegate.stream(forProvider(prompt)));
    }

    private Prompt forProvider(Prompt prompt) {
        // Spring AI 2 expects fully resolved provider options. Only carry the
        // declaration created by ProtectedTools across the review boundary.
        var approved = (ToolCallingChatOptions) prompt.getOptions();
        var options = getOptions().mutate().toolCallbacks(approved.getToolCallbacks()).build();
        return new Prompt(prompt.getInstructions(), options);
    }

    static boolean supported(ChatOptions options) {
        if (options != null && options.getStopSequences() != null && !options.getStopSequences().isEmpty()) {
            return false;
        }
        if (options == null || options.getClass() == CHAT_OPTIONS) {
            return true;
        }
        if (!(options instanceof ToolCallingChatOptions tools)
                || (tools.getToolCallbacks() != null && !tools.getToolCallbacks().isEmpty())
                || (tools.getToolContext() != null && !tools.getToolContext().isEmpty())) {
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
            // Transport belongs to the dedicated SDK clients, never to request options.
            return openAi.getBaseUrl() == null && openAi.getApiKey() == null && openAi.getCredential() == null
                    && openAi.getProxy() == null && openAi.getOrganizationId() == null
                    && openAi.getDeploymentName() == null && openAi.getMicrosoftFoundryServiceVersion() == null
                    && !openAi.isGitHubModels() && !openAi.isMicrosoftFoundry()
                    && openAi.getToolChoice() == null && openAi.getResponseFormat() == null
                    && (openAi.getLogitBias() == null || openAi.getLogitBias().isEmpty())
                    && openAi.getVerbosity() == null && openAi.getReasoningEffort() == null
                    && openAi.getServiceTier() == null && openAi.getUser() == null && openAi.getStreamOptions() == null
                    && openAi.getPromptCacheKey() == null && openAi.getOutputAudio() == null
                    && openAi.getOutputModalities() == null && !Boolean.TRUE.equals(openAi.getReplayReasoningContent())
                    && !Boolean.TRUE.equals(openAi.getStore())
                    && (openAi.getN() == null || openAi.getN() == 1)
                    && (openAi.getExtraBody() == null || openAi.getExtraBody().isEmpty())
                    && (openAi.getCustomHeaders() == null || openAi.getCustomHeaders().isEmpty())
                    && (openAi.getMetadata() == null || openAi.getMetadata().isEmpty());
        }
    }
}

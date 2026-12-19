package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import incognito.Conversation;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ChatModelCallAdvisor;
import org.springframework.ai.chat.client.advisor.ChatModelStreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.ToolAdvisor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

public final class IncognitoAdvisor implements CallAdvisor, StreamAdvisor, ToolAdvisor {

    private static final String LOOKUP = IncognitoAdvisor.class.getName() + ".lookup";
    private static final String CONVERSATION = IncognitoAdvisor.class.getName() + ".conversation";
    private final Detector detector;
    private final DispatchReview review;
    private final String trustedSystemPrompt;

    public static ChatClient.Builder builder(ChatModel model, Detector detector, DispatchReview review) {
        return builder(model, detector, review, null);
    }

    public static ChatClient.Builder builder(ChatModel model, Detector detector, DispatchReview review,
            String trustedSystemPrompt) {
        var advisor = new IncognitoAdvisor(detector, review, trustedSystemPrompt);
        return ChatClient.builder(advisor.new GuardedModel(Objects.requireNonNull(model))).defaultAdvisors(advisor);
    }

    public static Consumer<ChatClient.AdvisorSpec> conversation(Conversation conversation, IdentityBinding... bindings) {
        return withHistory(conversation, 0, bindings);
    }

    public static Consumer<ChatClient.AdvisorSpec> withHistory(Conversation conversation, int previousTurns,
            IdentityBinding... bindings) {
        var context = new ConversationContext(conversation, previousTurns, Conversation.HistoryView.AS_RECORDED,
                List.of(bindings));
        return spec -> spec.param(CONVERSATION, context);
    }

    public static Consumer<ChatClient.AdvisorSpec> withConfirmedHistory(Conversation conversation, int previousTurns,
            IdentityBinding... bindings) {
        var context = new ConversationContext(conversation, previousTurns, Conversation.HistoryView.CONFIRMED_REFERENCES,
                List.of(bindings));
        return spec -> spec.param(CONVERSATION, context);
    }

    public static Consumer<ChatClient.AdvisorSpec> lookup(String name, Supplier<? extends Record> read) {
        var binding = new Lookup(Objects.requireNonNull(name), Objects.requireNonNull(read));
        return spec -> spec.param(LOOKUP, binding);
    }

    private static final class Lookup {
        private final String name;
        private final Supplier<? extends Record> read;

        private Lookup(String name, Supplier<? extends Record> read) {
            this.name = name;
            this.read = read;
        }
    }

    private IncognitoAdvisor(Detector detector, DispatchReview review, String trustedSystemPrompt) {
        if (trustedSystemPrompt != null && trustedSystemPrompt.isBlank()) {
            throw new IllegalArgumentException("Trusted system prompt must be nonblank");
        }
        this.trustedSystemPrompt = trustedSystemPrompt;
        this.detector = Objects.requireNonNull(detector);
        this.review = Objects.requireNonNull(review);
    }

    @Override
    public String getName() {
        return "IncognitoAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        requireDirectChain(chain.getCallAdvisors(), ChatModelCallAdvisor.class);
        var context = context(request);
        try (var turn = context == null ? null : context.begin()) {
            var response = chain.nextCall(protect(request, context, turn));
            if (turn != null) {
                ConversationCompletion.commit(turn, response);
            }
            return response;
        }
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> {
            requireDirectChain(chain.getStreamAdvisors(), ChatModelStreamAdvisor.class);
            var context = context(request);
            if (context == null) {
                return stream(request, chain, null, null);
            }
            return Flux.using(context::begin, turn -> ConversationCompletion.track(turn,
                    stream(request, chain, context, turn)), Conversation.Turn::close);
        });
    }

    private Flux<ChatClientResponse> stream(ChatClientRequest request, StreamAdvisorChain chain,
            ConversationContext context, Conversation.Turn turn) {
        return Mono.fromCallable(() -> protect(request, context, turn))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(chain::nextStream);
    }

    private static ConversationContext context(ChatClientRequest request) {
        return request.context().get(CONVERSATION) instanceof ConversationContext context ? context : null;
    }

    private void requireDirectChain(List<?> advisors, Class<?> terminal) {
        if (advisors.size() != 2 || advisors.getFirst() != this || advisors.getLast().getClass() != terminal) {
            throw new IllegalStateException("Incognito requires a dedicated chat client without additional advisors");
        }
    }

    private ChatClientRequest protect(ChatClientRequest request, ConversationContext conversation,
            Conversation.Turn turn) {
        var messages = request.prompt().getInstructions();
        boolean withSystem = trustedSystemPrompt != null;
        if (messages.size() != (withSystem ? 2 : 1) || messages.getLast().getClass() != UserMessage.class) {
            throw new IllegalStateException("Expected one plain user message");
        }
        var context = request.context();
        var lookup = context.get(LOOKUP) instanceof Lookup binding ? binding : null;
        if (context.size() != (lookup == null ? 0 : 1) + (conversation == null ? 0 : 1)) {
            throw new IllegalStateException("Unsupported advisor parameters");
        }
        if (withSystem && (messages.getFirst().getClass() != SystemMessage.class
                || !trustedSystemPrompt.equals(messages.getFirst().getText()))) {
            throw new IllegalStateException("System message differs from the trusted literal");
        }
        var user = (UserMessage) messages.getLast();
        if (!user.getMedia().isEmpty() || !DedicatedChatModel.supported(request.prompt().getOptions())) {
            throw new IllegalStateException("Unsupported media, tools or chat options");
        }
        List<String> messagesToSend;
        if (conversation != null) {
            messagesToSend = conversation.review(turn, user.getText(), detector, review);
        }
        else {
            try (var scope = new Scope()) {
                messagesToSend = List.of(ProtectedChat.reviewedText(scope, user.getText(), detector, review::approve));
            }
        }
        return new ChatClientRequest(new ReviewedPrompt(this, messagesToSend, lookup, turn), Map.of());
    }

    private static final class ReviewedPrompt extends Prompt {
        private final IncognitoAdvisor issuer;
        private final List<String> messages;
        private final Conversation.Turn turn;
        private final Lookup lookup;
        private final AtomicBoolean consumed = new AtomicBoolean();

        private ReviewedPrompt(IncognitoAdvisor issuer, List<String> messages, Lookup lookup, Conversation.Turn turn) {
            super(messages.getLast());
            this.issuer = issuer;
            this.messages = messages;
            this.lookup = lookup;
            this.turn = turn;
        }

        private void checkActive() {
            if (turn != null) {
                turn.checkActive();
            }
        }
    }

    private final class GuardedModel implements ChatModel {
        private final ChatModel delegate;

        private GuardedModel(ChatModel delegate) {
            this.delegate = DedicatedChatModel.wrap(delegate);
        }

        @Override
        public ChatOptions getOptions() {
            // A plain builder would silently discard caller-supplied tool callbacks
            // before we could reject them in the advisor.
            var options = delegate.getOptions();
            return options instanceof ToolCallingChatOptions
                    ? options : ProtectedChat.protectedOptions();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            var approved = consume(prompt);
            var source = outbound(approved);
            var lookup = approved.lookup;
            if (lookup == null) {
                return delegate.call(source);
            }
            try (var scope = new Scope()) {
                return new ProtectedTools(delegate, approved.turn)
                        .callProtected(scope, source, lookup.name, lookup.read);
            }
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.defer(() -> {
                var approved = consume(prompt);
                var source = outbound(approved);
                var lookup = approved.lookup;
                if (lookup == null) {
                    return delegate.stream(source);
                }
                return Flux.using(Scope::new, scope -> new ProtectedTools(delegate, approved.turn)
                        .streamProtected(scope, source, lookup.name, lookup.read), Scope::close);
            });
        }

        private ReviewedPrompt consume(Prompt prompt) {
            if (!(prompt instanceof ReviewedPrompt approved) || approved.issuer != IncognitoAdvisor.this
                    || !approved.consumed.compareAndSet(false, true)) {
                throw new IllegalStateException("An unused approved prompt is required");
            }
            approved.checkActive();
            return approved;
        }

        private Prompt outbound(ReviewedPrompt approved) {
            var messages = new ArrayList<Message>();
            if (trustedSystemPrompt != null) {
                messages.add(new SystemMessage(trustedSystemPrompt));
            }
            approved.messages.forEach(text -> messages.add(new UserMessage(text)));
            return new Prompt(List.copyOf(messages), ProtectedChat.protectedOptions());
        }
    }
}

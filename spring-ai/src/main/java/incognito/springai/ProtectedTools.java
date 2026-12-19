package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import incognito.Conversation;
import incognito.Scope;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.part.StreamingParts;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

public final class ProtectedTools {

    private record Declaration(ToolDefinition definition) implements ToolCallback {
        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String arguments) {
            throw new IllegalStateException("Automatic tool execution is disabled");
        }
    }

    private final ChatModel model;
    private final Conversation.Turn turn;

    public ProtectedTools(ChatModel model) {
        this(model, null);
    }

    ProtectedTools(ChatModel model, Conversation.Turn turn) {
        this.model = DedicatedChatModel.wrap(model);
        this.turn = turn;
    }

    public ChatResponse call(Scope scope, Record input, String name, Supplier<? extends Record> lookup) {
        Objects.requireNonNull(lookup);
        return callProtected(scope, ProtectedChat.protectedPrompt(ProtectedChat.render(scope, input)), name, lookup);
    }

    ChatResponse callProtected(Scope scope, Prompt source, String name, Supplier<? extends Record> lookup) {
        checkActive();
        var first = model.call(initialPrompt(source, name));
        var call = approvedCall(first, name);
        if (call.isEmpty()) {
            return first;
        }
        var answer = model.call(followUp(scope, source, call.get(), lookup));
        checkBudget(answer);
        return answer;
    }

    public Flux<ChatResponse> stream(Scope scope, Record input, String name, Supplier<? extends Record> lookup) {
        return Flux.defer(() -> {
            Objects.requireNonNull(lookup);
            var source = ProtectedChat.protectedPrompt(ProtectedChat.render(scope, input));
            return streamProtected(scope, source, name, lookup);
        });
    }

    Flux<ChatResponse> streamProtected(Scope scope, Prompt source, String name, Supplier<? extends Record> lookup) {
        return Flux.defer(() -> {
            checkActive();
            var pending = new AtomicReference<AssistantMessage.ToolCall>();
            return model.stream(initialPrompt(source, name))
                    .transform(this::validatedTurn)
                    .<ChatResponse>handle((chunk, sink) -> {
                        var call = approvedCall(chunk, name);
                        if (call.isPresent()) {
                            pending.set(call.get());
                        }
                        else {
                            sink.next(chunk);
                        }
                    })
                    .concatWith(Flux.defer(() -> {
                        var call = pending.get();
                        if (call == null) {
                            return Flux.empty();
                        }
                        return Mono.fromCallable(() -> followUp(scope, source, call, lookup))
                                .subscribeOn(Schedulers.boundedElastic())
                                .flatMapMany(model::stream)
                                .transform(this::validatedTurn)
                                .doOnNext(ProtectedTools::checkBudget)
                                .transform(this::verifyFollowUp);
                    }));
        });
    }

    private Flux<ChatResponse> verifyFollowUp(Flux<ChatResponse> chunks) {
        if (turn == null) {
            return chunks;
        }
        var hasText = new AtomicBoolean();
        return chunks.doOnNext(chunk -> {
            var text = chunk.getResult().getOutput().getText();
            if (text != null && !text.isBlank()) {
                hasText.set(true);
            }
        }).doOnComplete(() -> {
            if (!hasText.get()) {
                throw new IllegalStateException("Incomplete conversation follow-up");
            }
        });
    }

    private void checkActive() {
        if (turn != null) {
            turn.checkActive();
        }
    }

    private Flux<ChatResponse> validatedTurn(Flux<ChatResponse> chunks) {
        var completed = new AtomicBoolean();
        var awaitingCall = new AtomicBoolean();
        return chunks.doOnNext(chunk -> checkActive()).filter(chunk -> !chunk.getResults().isEmpty()).filter(chunk -> {
            if (completed.get()) {
                throw new IllegalStateException("Unexpected generation after completed turn");
            }
            var reason = chunk.getResult().getMetadata().getFinishReason();
            var message = singleMessage(chunk);
            // Spring AI 2 emits argument fragments before the assembled call. They
            // are absent from getToolCalls() and must never reach a subscriber.
            var parts = message.getParts();
            long fragments = parts.stream().filter(ToolCallPart.class::isInstance)
                    .filter(StreamingParts::isPartial).count();
            if (fragments > 0) {
                if (fragments != parts.size() || (reason != null && !reason.isBlank())) {
                    throw new IllegalStateException("Unexpected mixed tool fragment");
                }
                awaitingCall.set(true);
                return false;
            }
            if (awaitingCall.getAndSet(false) && !message.hasToolCalls()) {
                throw new IllegalStateException("Missing assembled tool call");
            }
            if (reason != null && !reason.isBlank()) {
                completed.set(true);
            }
            return true;
        }).doOnComplete(() -> {
            if (awaitingCall.get()) {
                throw new IllegalStateException("Incomplete tool call");
            }
        });
    }

    private static Prompt initialPrompt(Prompt source, String name) {
        if (!name.matches("[a-zA-Z][a-zA-Z0-9_]{0,63}")) {
            throw new IllegalArgumentException("Invalid tool name");
        }
        var definition = ToolDefinition.builder().name(name)
                .description("Read the authorized record for this request. Takes no arguments.")
                .inputSchema("{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}").build();
        var options = ToolCallingChatOptions.builder()
                .toolCallbacks(new Declaration(definition)).build();
        return new Prompt(List.copyOf(source.getInstructions()), options);
    }

    private static Optional<AssistantMessage.ToolCall> approvedCall(ChatResponse first, String name) {
        var message = singleMessage(first);
        if (!message.hasToolCalls() && !toolFinish(first)) {
            return Optional.empty();
        }
        var calls = message.getToolCalls();
        if (calls.size() != 1 || !toolFinish(first)) {
            throw new IllegalStateException("Expected a single tool call");
        }
        var call = calls.getFirst();
        if (!name.equals(call.name()) || !"function".equals(call.type()) || call.id() == null
                || !call.id().matches("[a-zA-Z0-9_-]{1,128}") || call.arguments() == null
                || call.arguments().length() > 64 || !call.arguments().matches("[ \\t\\r\\n]*\\{[ \\t\\r\\n]*}[ \\t\\r\\n]*")) {
            throw new IllegalStateException("Unapproved tool request");
        }
        return Optional.of(new AssistantMessage.ToolCall(call.id(), "function", name, "{}"));
    }

    private Prompt followUp(Scope scope, Prompt source, AssistantMessage.ToolCall call,
            Supplier<? extends Record> lookup) {
        scope.checkOpen();
        checkActive();
        String protectedResult;
        try {
            protectedResult = ProtectedChat.render(scope, lookup.get());
        }
        catch (RuntimeException failure) {
            throw new IllegalStateException("Local lookup or protection failed");
        }
        checkActive();
        var request = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
        var result = new ToolResponseMessage.ToolResponse(call.id(), call.name(), protectedResult);
        var reply = ToolResponseMessage.builder().responses(List.of(result)).build();
        var finalOptions = ToolCallingChatOptions.builder().build();
        var messages = new ArrayList<>(source.getInstructions());
        messages.add(request);
        messages.add(reply);
        return new Prompt(messages, finalOptions);
    }

    private static boolean toolFinish(ChatResponse response) {
        return "tool_calls".equalsIgnoreCase(response.getResult().getMetadata().getFinishReason());
    }

    private static void checkBudget(ChatResponse answer) {
        if (singleMessage(answer).hasToolCalls() || toolFinish(answer)) {
            throw new IllegalStateException("Tool budget exhausted");
        }
    }

    private static AssistantMessage singleMessage(ChatResponse response) {
        if (response.getResults().size() != 1) {
            throw new IllegalStateException("Expected one generation");
        }
        return response.getResult().getOutput();
    }
}

package incognito.springai;

import java.lang.reflect.RecordComponent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import incognito.springai.DispatchRejectedException.Reason;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

public final class ProtectedChat {

    private static final Pattern SLOT = Pattern.compile("\\{([a-zA-Z_][a-zA-Z_0-9]*)}");

    private record Template(String text, List<RecordComponent> fields) {}

    private static final ClassValue<Template> TEMPLATES = new ClassValue<>() {
        @Override
        protected Template computeValue(Class<?> type) {
            return inspect(type);
        }
    };

    private final ChatModel model;

    public ProtectedChat(ChatModel model) {
        this.model = DedicatedChatModel.wrap(model);
    }

    public ChatResponse call(Scope scope, Record input) {
        return model.call(protectedPrompt(render(scope, input)));
    }

    public Flux<ChatResponse> stream(Scope scope, Record input) {
        return Flux.defer(() -> model.stream(protectedPrompt(render(scope, input))));
    }

    public ChatResponse callReviewed(Scope scope, String input, Detector detector, Predicate<String> review) {
        return model.call(protectedPrompt(reviewedText(scope, input, withBaseline(detector), review)));
    }

    public Flux<ChatResponse> streamReviewed(Scope scope, String input, Detector detector, Predicate<String> review) {
        return Flux.using(() -> reviewBatch(scope),
                batch -> Mono.fromCallable(() -> reviewCandidate(batch, input, withBaseline(detector), review))
                        .subscribeOn(Schedulers.boundedElastic())
                        .flatMapMany(candidate -> {
                            // A cancelled subscription discards a late review result before publication.
                            var prompt = protectedPrompt(candidate);
                            batch.commit();
                            return model.stream(prompt);
                        }),
                Scope.Batch::close);
    }

    private static Detector withBaseline(Detector detector) {
        return Detector.combine(detector, Detector.baseline());
    }

    private static Scope.Batch reviewBatch(Scope scope) {
        return detect(() -> scope.beginBatch());
    }

    static String reviewedText(Scope scope, String input, Detector detector, Predicate<String> review) {
        try (var batch = reviewBatch(scope)) {
            var candidate = reviewCandidate(batch, input, detector, review);
            batch.commit();
            return candidate;
        }
    }

    private static String reviewCandidate(Scope.Batch batch, String input, Detector detector, Predicate<String> review) {
        var candidate = detect(() -> batch.detectAndProtect(input, detector));
        if (candidate.tokens().isEmpty()) {
            throw new DispatchRejectedException(Reason.NO_DETECTIONS);
        }
        requireApproval(candidate.text(), review);
        return candidate.text();
    }

    private static <T> T detect(Supplier<T> operation) {
        try {
            return operation.get();
        }
        catch (RejectedExecutionException failure) {
            throw new DispatchRejectedException(Reason.DETECTION_OVERLOADED);
        }
        catch (RuntimeException failure) {
            throw new DispatchRejectedException(Reason.DETECTION_FAILED);
        }
    }

    static void requireApproval(String candidate, Predicate<String> review) {
        boolean approved;
        try {
            approved = review.test(candidate);
        }
        catch (RuntimeException failure) {
            throw new DispatchRejectedException(Reason.REVIEW_FAILED);
        }
        if (!approved) {
            throw new DispatchRejectedException(Reason.REVIEW_DENIED);
        }
    }

    static Prompt protectedPrompt(String protectedText) {
        return new Prompt(protectedText, protectedOptions());
    }

    static ToolCallingChatOptions protectedOptions() {
        return ToolCallingChatOptions.builder().internalToolExecutionEnabled(false).build();
    }

    private static Template inspect(Class<?> type) {
        var prompt = type.getAnnotation(ProtectedPrompt.class);
        if (prompt == null || prompt.value().isBlank()) {
            throw new IllegalArgumentException("A static protected prompt is required");
        }
        var fields = new LinkedHashMap<String, RecordComponent>();
        for (var field : type.getRecordComponents()) {
            var sensitive = field.getAnnotation(Sensitive.class);
            if (sensitive == null || field.getType() != String.class
                    || !sensitive.value().matches("[A-Z][A-Z0-9_]{0,47}")) {
                throw new IllegalArgumentException("Every field must be a classified string");
            }
            fields.put(field.getName(), field);
        }
        validateTemplate(prompt.value(), fields);
        return new Template(prompt.value(), List.copyOf(fields.values()));
    }

    static String render(Scope scope, Record input) {
        var template = TEMPLATES.get(input.getClass());
        try (var batch = scope.beginBatch()) {
            var tokens = new LinkedHashMap<String, String>();
            for (var field : template.fields()) {
                var label = field.getAnnotation(Sensitive.class).value();
                tokens.put(field.getName(), batch.issue(label, read(input, field)));
            }
            String result = SLOT.matcher(template.text()).replaceAll(match -> tokens.get(match.group(1)));
            batch.commit();
            return result;
        }
    }

    private static void validateTemplate(String template, Map<String, RecordComponent> fields) {
        var slots = SLOT.matcher(template).results().map(match -> match.group(1)).toList();
        String literal = SLOT.matcher(template).replaceAll("");
        if (fields.isEmpty() || !fields.keySet().equals(new HashSet<>(slots))
                || literal.contains("{") || literal.contains("}")) {
            throw new IllegalArgumentException("Prompt slots must match the record fields");
        }
    }

    private static String read(Record input, RecordComponent field) {
        try {
            var value = (String) field.getAccessor().invoke(input);
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Missing sensitive value");
            }
            return value;
        }
        catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Cannot read protected field");
        }
    }
}

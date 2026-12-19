package incognito.springai;

import incognito.Conversation;
import org.springframework.ai.chat.client.ChatClientResponse;
import reactor.core.publisher.Flux;

final class ConversationCompletion {
    private boolean hasText;
    private boolean stopped;

    static void commit(Conversation.Turn turn, ChatClientResponse response) {
        var completion = new ConversationCompletion();
        completion.accept(response);
        completion.finish(turn, false);
    }

    static Flux<ChatClientResponse> track(Conversation.Turn turn, Flux<ChatClientResponse> responses) {
        var completion = new ConversationCompletion();
        return responses.doOnNext(response -> {
            turn.checkActive();
            completion.accept(response);
        }).doOnComplete(() -> completion.finish(turn, true));
    }

    private void accept(ChatClientResponse response) {
        var chat = response.chatResponse();
        if (chat == null || chat.getResults().isEmpty()) {
            return;
        }
        if (stopped || chat.getResults().size() != 1 || chat.getResult().getOutput().hasToolCalls()) {
            throw new IllegalStateException("Unexpected conversation response");
        }
        var generation = chat.getResult();
        var text = generation.getOutput().getText();
        hasText |= text != null && !text.isBlank();
        var reason = generation.getMetadata().getFinishReason();
        if (reason != null && !reason.isBlank()) {
            if (!"stop".equalsIgnoreCase(reason)) {
                throw new IllegalStateException("Conversation response did not finish normally");
            }
            stopped = true;
        }
    }

    private void finish(Conversation.Turn turn, boolean streaming) {
        if (!hasText || streaming && !stopped) {
            throw new IllegalStateException("Incomplete conversation response");
        }
        turn.commit();
    }
}

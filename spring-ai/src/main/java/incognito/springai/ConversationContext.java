package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;

import incognito.Conversation;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.springai.DispatchRejectedException.Reason;

final class ConversationContext {
    private final Conversation conversation;
    private final int previousTurns;
    private final Conversation.HistoryView view;
    private final List<IdentityBinding> bindings;

    ConversationContext(Conversation conversation, int previousTurns, Conversation.HistoryView view,
            List<IdentityBinding> bindings) {
        this.conversation = Objects.requireNonNull(conversation);
        if (previousTurns < 0) {
            throw new IllegalArgumentException("History window cannot be negative");
        }
        this.previousTurns = previousTurns;
        this.view = view;
        this.bindings = List.copyOf(bindings);
    }

    Conversation.Turn begin() {
        return conversation.begin();
    }

    List<String> review(Conversation.Turn turn, String input, Detector detector, DispatchReview review) {
        var messages = new ArrayList<String>();
        try {
            var current = turn.protect(input, detector, bindings);
            messages.addAll(turn.replay(previousTurns, view));
            messages.add(current);
        }
        catch (Conversation.NoDetectionsException failure) {
            throw new DispatchRejectedException(Reason.NO_DETECTIONS);
        }
        catch (RejectedExecutionException failure) {
            throw new DispatchRejectedException(Reason.DETECTION_OVERLOADED);
        }
        catch (RuntimeException failure) {
            throw new DispatchRejectedException(Reason.DETECTION_FAILED);
        }
        for (var message : messages) {
            turn.checkActive();
            ProtectedChat.requireApproval(message, review::approve);
        }
        turn.checkActive();
        return List.copyOf(messages);
    }
}

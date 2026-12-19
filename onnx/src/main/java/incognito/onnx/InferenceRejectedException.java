package incognito.onnx;

import java.util.concurrent.RejectedExecutionException;

import incognito.onnx.InferenceObserver.Outcome;

public final class InferenceRejectedException extends RejectedExecutionException {

    private final Outcome outcome;

    public InferenceRejectedException(Outcome outcome) {
        super(outcome == Outcome.TIMEOUT ? "Local inference queue timeout" : "Local inference queue full");
        if (outcome != Outcome.QUEUE_FULL && outcome != Outcome.TIMEOUT) {
            throw new IllegalArgumentException("Invalid inference rejection");
        }
        this.outcome = outcome;
    }

    public Outcome outcome() {
        return outcome;
    }
}

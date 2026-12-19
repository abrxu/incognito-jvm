package incognito.springai;

public final class DispatchRejectedException extends IllegalStateException {

    public enum Reason {
        DETECTION_FAILED, NO_DETECTIONS, REVIEW_FAILED, REVIEW_DENIED, DETECTION_OVERLOADED
    }

    private final Reason reason;

    DispatchRejectedException(Reason reason) {
        super(switch (reason) {
            case DETECTION_FAILED -> "Local detection or substitution failed";
            case DETECTION_OVERLOADED -> "Local detection overloaded";
            case NO_DETECTIONS -> "No sensitive spans were detected";
            case REVIEW_FAILED -> "Local dispatch review failed";
            case REVIEW_DENIED -> "Free text was not approved for dispatch";
        });
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}

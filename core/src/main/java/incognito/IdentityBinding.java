package incognito;

public record IdentityBinding(String type, int start, int end, String applicationId, String relation,
        String previousToken) {

    public IdentityBinding(String type, int start, int end, String applicationId, String relation) {
        this(type, start, end, applicationId, relation, null);
    }

    public IdentityBinding {
        if (start < 0 || end <= start || !TokenScanner.validLabel(type)
                || applicationId == null || applicationId.isBlank()
                || ("PERSON".equals(type) ? relation != null : !TokenScanner.validLabel(relation))) {
            throw new IllegalArgumentException("Invalid identity binding");
        }
        if (previousToken != null && (relation == null || !TokenScanner.matches(previousToken)
                || !previousToken.startsWith("<" + type + ":"))) {
            throw new IllegalArgumentException("Expected a previous attribute token of the same type");
        }
    }

    public static IdentityBinding person(int start, int end, String applicationId) {
        return new IdentityBinding("PERSON", start, end, applicationId, null);
    }

    public static IdentityBinding attribute(String type, int start, int end, String applicationId, String relation) {
        if (relation == null) {
            throw new IllegalArgumentException("An attribute requires a relationship");
        }
        return new IdentityBinding(type, start, end, applicationId, relation);
    }

    public static IdentityBinding replacing(String type, int start, int end, String applicationId, String relation,
            String previousToken) {
        if (previousToken == null) {
            throw new IllegalArgumentException("A correction requires a previous token");
        }
        return new IdentityBinding(type, start, end, applicationId, relation, previousToken);
    }

    @Override
    public String toString() {
        return "IdentityBinding[type=" + type + ", start=" + start + ", end=" + end + "]";
    }
}

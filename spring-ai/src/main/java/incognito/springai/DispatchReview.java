package incognito.springai;

@FunctionalInterface
public interface DispatchReview {

    boolean approve(String protectedText);
}

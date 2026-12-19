package incognito.springai;

import java.time.Duration;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import incognito.Detector;
import incognito.springai.DispatchRejectedException.Reason;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.model.ChatModel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DispatchRejectionTests {

    @ParameterizedTest
    @EnumSource(Reason.class)
    void explainsLocalFailureWithoutRetainingCandidateOrOriginal(Reason reason) {
        var calls = new AtomicInteger();
        ChatModel model = prompt -> {
            calls.incrementAndGet();
            throw new AssertionError("Unexpected model invocation");
        };
        Detector detector = text -> {
            if (reason == Reason.DETECTION_OVERLOADED) {
                throw new RejectedExecutionException(text);
            }
            if (reason == Reason.DETECTION_FAILED) {
                throw new IllegalArgumentException(text);
            }
            return Detector.baseline().detect(text);
        };
        var client = IncognitoAdvisor.builder(model, detector, candidate -> {
            if (reason == Reason.REVIEW_FAILED) {
                throw new IllegalArgumentException(candidate);
            }
            return false;
        }).build();
        String raw = reason == Reason.NO_DETECTIONS ? "private" : "private a@example.org";
        for (boolean stream : new boolean[]{false, true}) {
            var request = client.prompt().user(raw);
            assertThatThrownBy(() -> {
                if (stream) {
                    request.stream().content().blockLast(Duration.ofSeconds(5));
                }
                else {
                    request.call().content();
                }
            }).isInstanceOfSatisfying(DispatchRejectedException.class,
                    failure -> assertThat(failure.reason()).isEqualTo(reason))
                    .hasNoCause().hasMessageNotContaining("private").hasMessageNotContaining("example.org");
        }
        assertThat(calls).hasValue(0);
    }
}

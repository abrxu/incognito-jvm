package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector.Hit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DetectorTests {
    @Test
    void configuredRulesValidateOnceAndKeepExpressionsOutOfErrors() {
        var rule = Detector.configuredPattern("TICKET", "TKT-[0-9]{4}", "rules[0]");
        assertThat(rule.detect("ID TKT-4821.")).containsExactly(new Hit("TICKET", 3, 11));
        assertThatIllegalArgumentException().isThrownBy(() ->
                Detector.configuredPattern("bad-label", "x", "rules[0]")).withMessageStartingWith("rules[0].type");
        for (String expression : List.of(" ", "a*", "private-value[")) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    Detector.configuredPattern("TICKET", expression, "rules[1]"))
                    .withMessageStartingWith("rules[1].pattern").withMessageNotContaining("private-value")
                    .withNoCause();
        }
    }

    @Test
    void retainsWholeMatchesAndRepeatedCaptureOffsetsInUtf16() {
        var pattern = Pattern.compile("id=(\\d+)");
        var whole = Detector.pattern("ID", pattern);
        var values = new RegexDetector("ID", pattern, 1);
        String text = "🔎 id=12 id=3 id=456";
        assertThat(whole.detect(text)).containsExactly(
                new Hit("ID", 3, 8), new Hit("ID", 9, 13), new Hit("ID", 14, 20));
        var hits = values.detect(text);
        assertThat(hits).containsExactly(new Hit("ID", 6, 8), new Hit("ID", 12, 13), new Hit("ID", 17, 20));
        assertThat(values.detect("id=7")).containsExactly(new Hit("ID", 3, 4));
        assertThat(values.detect("no value")).isEmpty();
        assertThatThrownBy(hits::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void mergesChainsWithoutMutatingSourceListsOrJoiningAdjacentHits() {
        var source = new ArrayList<>(List.of(new Hit("ID", 4, 6), new Hit("ID", 0, 2)));
        var original = List.copyOf(source);
        var combined = Detector.combine(text -> source, text -> List.of(), text -> List.of(
                new Hit("ID", 1, 4), new Hit("NAME", 3, 5), new Hit("ID", 6, 7)));
        var hits = combined.detect("1234567");
        assertThat(source).isEqualTo(original);
        source.clear();
        assertThat(hits).containsExactly(new Hit("SENSITIVE", 0, 6), new Hit("ID", 6, 7));
        assertThatThrownBy(hits::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsEitherHalfOfASurrogatePairEvenInsideAnotherDetection() {
        Detector full = text -> List.of(new Hit("NAME", 0, 5));
        for (var invalid : List.of(new Hit("ID", 0, 1), new Hit("ID", 1, 5))) {
            var combined = Detector.combine(full, text -> List.of(invalid));
            assertThatIllegalArgumentException().isThrownBy(() -> combined.detect("😀Ana"))
                    .withMessage("Invalid detection").withNoCause();
        }
    }

    @Test
    void mergesOverlapsOnCodePointBoundariesAndKeepsAdjacentPairsSeparate() {
        var combined = Detector.combine(text -> List.of(new Hit("ID", 0, 3), new Hit("ID", 5, 7)),
                text -> List.of(new Hit("NAME", 2, 5)));
        assertThat(combined.detect("😀Ana😀")).containsExactly(
                new Hit("SENSITIVE", 0, 5), new Hit("ID", 5, 7));
    }

    @Test
    void validatesEveryHitEvenWhenAnEarlierSpanContainsIt() {
        var full = new Hit("A" + "_9".repeat(23) + "Z", 0, 3);
        assertThat(Detector.combine(text -> List.of(full)).detect("abc")).containsExactly(full);
        for (var invalid : List.of(new Hit("X", -1, 1), new Hit("X", 1, 1), new Hit("X", 1, 4),
                new Hit("X".repeat(49), 1, 2), new Hit("0X", 1, 2), new Hit("x", 1, 2))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Detector.combine(text -> List.of(full, invalid)).detect("abc"))
                    .withMessage("Invalid detection");
        }
    }
}

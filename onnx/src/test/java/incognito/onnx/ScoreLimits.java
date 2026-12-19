package incognito.onnx;

import static org.assertj.core.api.Assertions.assertThat;

// Coverage is checked separately. Splitting a wrong-type span can preserve coverage
// and the exact count while increasing the number of unmatched predictions.
record ScoreLimits(int minimumExact, int maximumUnmatched, int maximumFalseAlarms, int maximumExcess) {
    void verify(String suite, Corpus.Scores scores) {
        assertThat(scores.exact).as("%s exact", suite).isGreaterThanOrEqualTo(minimumExact);
        assertThat(scores.predicted - scores.exact).as("%s unmatched predictions", suite)
                .isLessThanOrEqualTo(maximumUnmatched);
        assertThat(scores.falseAlarms).as("%s controls", suite).isLessThanOrEqualTo(maximumFalseAlarms);
        assertThat(scores.excessUnits).as("%s excess", suite).isLessThanOrEqualTo(maximumExcess);
    }
}

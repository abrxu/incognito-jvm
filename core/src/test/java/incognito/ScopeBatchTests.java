package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ScopeBatchTests {

    @Test
    void commitsOnceWithoutReplacingAnOverlappingBatchOrPriorGraph() {
        try (var scope = new Scope(); var first = scope.beginBatch(); var second = scope.beginBatch()) {
            var original = scope.issue("PERSON", "Ana");
            var phone = scope.issue("PHONE", "0000");
            scope.link(original, "USES", phone);
            var graph = scope.snapshot();
            var one = first.issue("PERSON", "Ana");
            var candidate = first.detectAndProtect("a@example.org", Detector.baseline());
            var two = second.issue("PERSON", "Ana");

            assertThat(scope.referencesFor("PERSON", "Ana")).containsExactly(original);
            assertThat(scope.referencesFor("EMAIL", "a@example.org")).isEmpty();
            second.commit();
            assertThat(scope.referencesFor("PERSON", "Ana")).containsExactlyInAnyOrder(original, two);
            first.commit();
            assertThat(scope.referencesFor("PERSON", "Ana")).containsExactlyInAnyOrder(original, one, two);
            assertThat(scope.restore(candidate.text(), Set.copyOf(candidate.tokens()))).isEqualTo("a@example.org");
            assertThat(scope.snapshot()).isEqualTo(graph);
            assertThatIllegalStateException().isThrownBy(first::commit);
            assertThatIllegalStateException().isThrownBy(() -> first.issue("PERSON", "another"));
            assertThatIllegalStateException().isThrownBy(() -> first.detectAndProtect("text", text -> {
                throw new AssertionError("Closed batches cannot invoke a detector");
            }));
        }
    }

    @Test
    void closingOrFailingAnOperationDiscardsAllStagedReferences() {
        try (var scope = new Scope()) {
            try (var abandoned = scope.beginBatch()) {
                abandoned.issue("PERSON", "Ana");
            }
            try (var invalid = scope.beginBatch()) {
                var token = invalid.issue("PERSON", "Ana");
                assertThatIllegalArgumentException().isThrownBy(() -> invalid.issue("EMAIL", token));
                assertThatIllegalStateException().isThrownBy(invalid::commit);
            }
            try (var failed = scope.beginBatch()) {
                failed.issue("PERSON", "Ana");
                assertThatIllegalStateException().isThrownBy(() -> failed.detectAndProtect("a", input ->
                        List.of(new Detector.Hit("EMAIL", 0, 2))));
                assertThatIllegalStateException().isThrownBy(failed::commit);
            }
            assertThat(scope.referenceCount()).isZero();
        }
    }

    @Test
    void detectorRunsOutsideTheScopeLockAndCannotCommitDuringDetection() {
        try (var scope = new Scope(); var batch = scope.beginBatch()) {
            batch.issue("PERSON", "Ana");
            batch.detectAndProtect("a@example.org", input -> {
                assertThat(Thread.holdsLock(scope)).isFalse();
                assertThatIllegalStateException().isThrownBy(() -> batch.issue("PERSON", "other"));
                assertThatIllegalStateException().isThrownBy(batch::commit);
                assertThat(scope.referenceCount()).isZero();
                return Detector.baseline().detect(input);
            });
            batch.commit();
            assertThat(scope.referenceCount()).isEqualTo(2);
        }
    }

    @Test
    void splitPairDiscardsEarlierWorkInTheSameBatch() {
        try (var scope = new Scope(); var batch = scope.beginBatch()) {
            batch.issue("PERSON", "Bia");
            assertThatIllegalStateException().isThrownBy(() -> batch.detectAndProtect("😀Ana", text ->
                    List.of(new Detector.Hit("PERSON", 1, 5))))
                    .withMessage("Detection or substitution failed").withNoCause();
            assertThatIllegalStateException().isThrownBy(batch::commit);
            assertThat(scope.referenceCount()).isZero();
        }
    }

    @Test
    void closingTheOwnerInvalidatesAllOutstandingWork() {
        try (var scope = new Scope(); var first = scope.beginBatch(); var second = scope.beginBatch()) {
            second.issue("PERSON", "Ana");
            assertThatIllegalStateException().isThrownBy(() -> first.detectAndProtect("a@example.org", input -> {
                scope.close();
                return Detector.baseline().detect(input);
            }));
            assertThatIllegalStateException().isThrownBy(first::commit);
            assertThatIllegalStateException().isThrownBy(second::commit);
            assertThatIllegalStateException().isThrownBy(() -> second.issue("PERSON", "another"));
            assertThatIllegalStateException().isThrownBy(scope::beginBatch);
        }
    }
}

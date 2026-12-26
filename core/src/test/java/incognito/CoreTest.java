package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class CoreTest {
    private final Scope scope = new Scope();

    @AfterEach
    void closeScope() {
        scope.close();
    }

    @Test
    void sharingAPhonePreservesBothPeopleAndTheirLinks() {
        var silva = scope.issue("PERSON", "João Silva");
        var pereira = scope.issue("PERSON", "João Pereira");
        var phone = scope.issue("PHONE", "0000");

        scope.link(silva, "USES", phone);
        scope.link(pereira, "USES", phone);

        assertThat(scope.snapshot().edges()).containsExactlyInAnyOrder(
                new Scope.Edge(silva, "USES", phone),
                new Scope.Edge(pereira, "USES", phone));
    }

    @Test
    void onlyOneCandidateCanBeConfirmedAndPriorSnapshotsRemainUnresolved() {
        var silva = scope.issue("PERSON", "João Silva");
        var pereira = scope.issue("PERSON", "João Pereira");
        var phone = scope.issue("PHONE", "0000");
        var pending = scope.pending("PERSON", "João", Set.of(silva, pereira));
        var before = scope.snapshot();

        assertThat(before.mentions().get(pending).resolved()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> scope.confirm(pending, phone));
        scope.confirm(pending, pereira);

        assertThat(scope.snapshot().mentions().get(pending).resolved()).contains(pereira);
        assertThat(before.mentions().get(pending).resolved()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> scope.confirm(pending, silva));
    }

    @Test
    void outOfOrderSpansRestoreTheOriginalMentionEvenAfterConfirmation() {
        var silva = scope.issue("PERSON", "João Silva");
        var pereira = scope.issue("PERSON", "João Pereira");
        var pending = scope.pending("PERSON", "João", Set.of(silva, pereira));
        var document = scope.issue("DOCUMENT", "12345678");
        scope.link(pending, "PRESENTED", document);
        var raw = "João apresentou 12345678.";

        var text = scope.protect(raw, List.of(
                new Scope.Span(16, 24, document),
                new Scope.Span(0, 4, pending)));
        scope.confirm(pending, pereira);

        assertThat(text).isEqualTo(pending + " apresentou " + document + ".");
        assertThat(scope.restore(text, Set.of(pending, document))).isEqualTo(raw);
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(text, Set.of(pending)));
    }

    @Test
    void anotherScopeCannotRestoreAnExplicitlyAllowedToken() {
        var token = scope.issue("PERSON", "João Silva");
        try (var other = new Scope()) {
            assertThatIllegalArgumentException().isThrownBy(() -> other.restore(token, Set.of(token)));
        }
    }

    @Test
    void protectionRejectsOverlapsMismatchesAndReservedTokens() {
        var token = scope.issue("PERSON", "João");
        var name = new Scope.Span(0, 4, token);

        assertThatIllegalArgumentException().isThrownBy(() -> scope.protect("João", List.of(name, name)));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.protect("José", List.of(name)));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.protect(token, List.of()));
    }

    @Test
    void aSingleManualSpanChecksOwnershipAndKeepsBothUnicodeBoundaries() {
        var original = "🧪$1\\";
        var raw = "🗂" + original + "📬";
        var token = scope.issue("CODE", original);
        var span = new Scope.Span(2, 2 + original.length(), token);
        var protectedText = scope.protect(raw, List.of(span));
        assertThat(protectedText).isEqualTo("🗂" + token + "📬");
        assertThat(scope.restore(protectedText, Set.of(token))).isEqualTo(raw);
        assertThatIllegalArgumentException().isThrownBy(() -> scope.protect(raw + token, List.of(span)));
        try (var other = new Scope()) {
            assertThatIllegalArgumentException().isThrownBy(() -> other.protect(raw, List.of(span)))
                    .withMessage("Unknown token");
        }
    }

    @Test
    void identicalNamesGetDistinctTokensAndTheSpanSelectsWhichToUse() {
        var first = scope.issue("PERSON", "João Silva");
        var second = scope.issue("PERSON", "João Silva");

        assertThat(second).isNotEqualTo(first);
        assertThat(scope.protect("João Silva", List.of(new Scope.Span(0, 10, first)))).isEqualTo(first);
    }

    @Test
    void baselineLocatesUnicodeEmailAndCpf() {
        var detector = Detector.baseline();

        assertThat(detector.detect("maría@example.org")).containsExactly(new Detector.Hit("EMAIL", 0, 17));
        assertThat(detector.detect("a@example.org 000.000.000-00")).containsExactlyInAnyOrder(
                new Detector.Hit("EMAIL", 0, 13), new Detector.Hit("CPF", 14, 28));
    }

    @Test
    void handlesLongUnbrokenInputBeforeAnAccentedAddress() {
        String prefix = "a".repeat(65000) + " ";
        String email = "olá+contato@example.org";
        assertThat(Detector.baseline().detect(prefix + email + ".")).containsExactly(
                new Detector.Hit("EMAIL", prefix.length(), prefix.length() + email.length()));
    }

    @Test
    void baselinePreservesQuotedMailboxesAfterAnInvalidAtSignAndMergesNumericLocalParts() {
        String prefix = "📦 @unknown\tContact ’";
        String first = "i.o'connell@example.org";
        String second = "00000000000@example.org";
        String text = prefix + first + "’ or " + second + ".";
        assertThat(Detector.baseline().detect(text)).containsExactly(
                new Detector.Hit("EMAIL", prefix.length(), prefix.length() + first.length()),
                new Detector.Hit("SENSITIVE", text.indexOf(second), text.length() - 1));
        assertThat(Detector.baseline().detect("👋 0000000000")).isEmpty();
    }

    @Test
    void detectedEmailCanBeRestoredFromReturnedTokens() {
        var raw = "Contato: maría@example.org";
        var email = scope.detectAndProtect(raw, Detector.baseline());

        assertThat(email.tokens()).hasSize(1);
        assertThat(email.text()).isEqualTo("Contato: " + email.tokens().getFirst()).doesNotContain("maría");
        assertThat(scope.restore(email.text(), Set.copyOf(email.tokens()))).isEqualTo(raw);
    }

    @Test
    void selectsOnlyExactTypesInTheCurrentMessageForLocalReview() {
        var earlier = scope.issue("EMAIL", "a@example.org");
        var message = scope.detectAndProtect("A B C", input -> List.of(
                new Detector.Hit("EMAIL", 0, 1), new Detector.Hit("EMAIL_WORK", 2, 3),
                new Detector.Hit("EMAIL", 4, 5)));
        var emails = message.tokensOfType("EMAIL");
        var tokens = message.tokens();

        assertThat(emails).containsExactlyInAnyOrder(tokens.getFirst(), tokens.getLast());
        assertThat(message.tokensOfType("PHONE")).isEmpty();
        assertThat(scope.restore(tokens.getLast() + " " + tokens.getFirst(), emails)).isEqualTo("C A");
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(earlier, emails));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(message.text(), emails));
        assertThatIllegalArgumentException().isThrownBy(() -> message.tokensOfType("EMAIL:"));
    }

    @Test
    void rejectsSplitPairsWithoutRetainingAnyNewReferences() {
        var original = scope.issue("PERSON", "Ana");
        var name = new Detector.Hit("PERSON", 2, 5);
        for (var half : List.of(new Detector.Hit("ID", 0, 1), new Detector.Hit("ID", 1, 2))) {
            assertThatIllegalStateException().isThrownBy(() ->
                    scope.detectAndProtect("😀Ana", text -> List.of(name, half)))
                    .withMessage("Detection or substitution failed").withNoCause();
            assertThat(scope.referenceCount()).isOne();
            assertThat(scope.referencesFor("PERSON", "Ana")).containsExactly(original);
        }
    }

    @Test
    void manualSpansCannotSplitPairsEvenWhenTheOriginalMatches() {
        String raw = "😀Ana";
        for (var half : List.of(new Scope.Span(0, 1, scope.issue("ID", raw.substring(0, 1))),
                new Scope.Span(1, 5, scope.issue("ID", raw.substring(1))))) {
            assertThatIllegalArgumentException().isThrownBy(() -> scope.protect(raw, List.of(half)))
                    .withMessage("Overlapping or mismatched span").withNoCause();
        }
    }

    @Test
    void restoresAdjacentHitsUsingUtf16Offsets() {
        var result = scope.detectAndProtect("😀Ana!", text -> List.of(
                new Detector.Hit("ID", 0, 2), new Detector.Hit("PERSON", 2, 5)));
        assertThat(result.text()).isEqualTo(String.join("", result.tokens()) + "!");
        assertThat(scope.restore(result.text(), Set.copyOf(result.tokens()))).isEqualTo("😀Ana!");
    }

    @Test
    void outOfOrderDetectionsKeepDetectorOrderInTheTokenList() {
        var message = scope.detectAndProtect("Ana Bia", text -> List.of(
                new Detector.Hit("PERSON", 4, 7), new Detector.Hit("PERSON", 0, 3)));
        var tokens = message.tokens();
        assertThat(message.text()).isEqualTo(tokens.getLast() + " " + tokens.getFirst());
        assertThat(scope.restore(tokens.getFirst(), Set.copyOf(tokens))).isEqualTo("Bia");
    }

    @Test
    void failedSubstitutionDiscardsOnlyTheNewTokensEvenAfterAValidHit() {
        var existing = scope.issue("PERSON", "Ana");
        var person = new Detector.Hit("PERSON", 0, 3);
        for (var invalid : List.of(new Detector.Hit("OTHER", 2, 4), new Detector.Hit("OTHER", 3, 4))) {
            assertThatIllegalStateException().isThrownBy(() ->
                    scope.detectAndProtect("Ana Bia", text -> List.of(person, invalid)))
                    .withMessage("Detection or substitution failed").withNoCause();
            assertThat(scope.referencesFor("PERSON", "Ana")).containsExactly(existing);
        }
        assertThatIllegalStateException().isThrownBy(() ->
                scope.detectAndProtect("Nothing " + existing, text -> List.of()));
    }

    @Test
    void detectionLeavesTheMonitorFreeAndRechecksTheScopeBeforeSubstitution() {
        Detector closing = text -> {
            assertThat(Thread.holdsLock(scope)).isFalse();
            scope.close();
            return List.of(new Detector.Hit("PERSON", 0, text.length()));
        };

        assertThatIllegalStateException().isThrownBy(() -> scope.detectAndProtect("Alex", closing))
                .withMessage("Scope closed");
        assertThatIllegalStateException().isThrownBy(() -> scope.detectAndProtect("Alex", text -> {
            throw new AssertionError();
        })).withMessage("Scope closed");
    }

    @Test
    void detectorFailureDoesNotExposeInput() {
        Detector failing = text -> {
            throw new IllegalStateException(text);
        };

        assertThatIllegalStateException().isThrownBy(() -> scope.detectAndProtect("secret", failing))
                .withMessageNotContaining("secret");
    }

    @Test
    void restorationTreatsReplacementGroupsAsLiteralText() {
        var token = scope.issue("CUSTOM", "$1");

        assertThat(scope.restore(token, Set.of(token))).isEqualTo("$1");
    }

    @Test
    void recognizesOnlyCompleteTokensEvenAfterAnUnfinishedPrefix() {
        String id = "abcdef01".repeat(4);
        String longest = "X" + "9_".repeat(23) + "Z";
        String literal = "😀 <a:" + id + "> <X:" + id.toUpperCase(java.util.Locale.ROOT)
                + "> <_:" + id + "> <" + longest + "X:" + id + "> <X:" + id.substring(1) + "> <X:";
        var first = scope.issue("X", "$1\\");
        var last = scope.issue(longest, "東京");
        var allowed = Set.of(first, last);
        String text = literal + first + last + first + "!";

        assertThat(scope.restore(text, allowed)).isEqualTo(literal + "$1\\東京$1\\!");
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(text, Set.of(first)))
                .withMessage("Disclosure denied");
        assertThatIllegalArgumentException().isThrownBy(() -> scope.protect(text, List.of()));
        String unknown = "<X:" + id + ">";
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(literal + unknown, Set.of(unknown)))
                .withMessage("Unknown token");
    }

    @Test
    void localReferencesAreTypedAndNeverDereferenceAResolvedAlias() {
        var alice = scope.issue("PERSON", "Alice Souza");
        var second = scope.issue("PERSON", "Alice Silva");
        var alias = scope.pending("PERSON", "Alice", Set.of(alice, second));
        scope.confirm(alias, alice);
        scope.issue("USERNAME", "Alice");
        assertThat(scope.referencesFor("PERSON", "Alice")).containsExactly(alias);
        assertThat(scope.referencesFor("PERSON", "Alice Souza")).containsExactly(alice);
        assertThatIllegalStateException().isThrownBy(() -> {
            scope.close();
            scope.referencesFor("PERSON", "Alice");
        });
    }

    @Test
    void closedScopeRejectsSnapshots() {
        scope.close();

        assertThatIllegalStateException().isThrownBy(scope::snapshot);
    }
}

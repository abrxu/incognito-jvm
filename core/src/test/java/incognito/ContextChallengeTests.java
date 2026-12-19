package incognito;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContextChallengeTests {

    private static final Detector MISS = ignored -> List.of();
    private static final Conversation.HistoryView RECORDED = Conversation.HistoryView.AS_RECORDED;

    @ParameterizedTest
    @CsvFileSource(resources = "/incognito/context-challenges.csv", delimiter = '|', numLinesToSkip = 1)
    void protectsStandaloneRepeatsAndAllowsUnrelatedHistory(String type, String value, String unrelated,
            String template) {
        try (var context = new Conversation()) {
            String history;
            try (var turn = context.begin()) {
                history = turn.protect(unrelated + " ref@example.org", Detector.baseline(), List.of());
                turn.commit();
            }
            String token;
            try (var turn = context.begin()) {
                token = turn.protect(value, text -> List.of(new Detector.Hit(type, 0, text.length())), List.of());
                assertThat(turn.replay(1, RECORDED)).containsExactly(history);
                turn.commit();
            }
            var input = unrelated + " " + template.replace("{value}", value);
            try (var turn = context.begin()) {
                var result = turn.protect(input, MISS, List.of());
                assertThat(result).isEqualTo(unrelated + " " + template.replace("{value}", token));
                assertThat(turn.replay(2, RECORDED)).containsExactly(history, token);
                turn.commit();
                assertThat(context.restore(result, Set.of(token))).isEqualTo(input);
            }
        }
    }

    @Test
    void replaysTheOriginalFragmentSequenceButDoesNotPropagateItsCheckDigitIntoDates() {
        var original = "84.692-7";
        try (var context = new Conversation()) {
            String protectedDocument;
            try (var turn = context.begin()) {
                protectedDocument = turn.protect(original, text -> List.of(new Detector.Hit("RG", 7, 8),
                        new Detector.Hit("RG", 0, 2), new Detector.Hit("RG", 3, 6),
                        new Detector.Hit("RG", 6, 7)), List.of());
                assertThat(protectedDocument).doesNotContain("-", "84.", "-7");
                turn.commit();
                var parts = Set.of("84", "692", "-", "7").stream()
                        .map(value -> context.referencesFor("RG", value).iterator().next())
                        .collect(Collectors.toSet());
                assertThat(context.restore(protectedDocument, parts)).isEqualTo(original);
            }
            try (var turn = context.begin()) {
                var date = "07/04/1984";
                assertThat(turn.protect(date + " RG " + original, MISS, List.of()))
                        .isEqualTo(date + " RG " + protectedDocument);
            }
        }
    }

    @Test
    void protectsThreeAdjacentPiecesInTheFirstMessageAndAcrossTurns() {
        try (var context = new Conversation(); var turn = context.begin()) {
            var result = turn.protect("12347 12347", text -> List.of(new Detector.Hit("ID", 0, 2),
                    new Detector.Hit("ID", 2, 4), new Detector.Hit("ID", 4, 5)), List.of());
            turn.commit();
            var document = context.referencesFor("ID", "12").iterator().next()
                    + context.referencesFor("ID", "34").iterator().next()
                    + context.referencesFor("ID", "7").iterator().next();
            assertThat(result).isEqualTo(document + " " + document);
            try (var next = context.begin()) {
                assertThat(next.protect("ID:12347", MISS, List.of())).isEqualTo("ID:" + document);
            }
        }
    }

    @Test
    void blocksReplayOfAStandaloneDigitOrAnIntactPreviouslyMissedFragmentSequence() {
        for (var missed : List.of("7", "12347")) {
            try (var context = new Conversation()) {
                try (var turn = context.begin()) {
                    turn.protect("Ticket " + missed + " for ref@example.org", Detector.baseline(), List.of());
                    turn.commit();
                }
                try (var turn = context.begin()) {
                    turn.protect("12347", text -> List.of(new Detector.Hit("ID", 0, 2),
                            new Detector.Hit("ID", 2, 4), new Detector.Hit("ID", 4, 5)), List.of());
                    assertThatThrownBy(() -> turn.replay(1, RECORDED)).isInstanceOf(IllegalStateException.class)
                            .hasMessageNotContaining(missed);
                }
                assertThat(context.referencesFor("ID", "7")).isEmpty();
            }
        }
    }

    @Test
    void unicodeSpacingPreservesAmbiguityAndAnExistingTokenCannotBeInjected() {
        try (var context = new Conversation(); var turn = context.begin()) {
            var name = "João\u00a0Lima";
            var other = "João\u2003Silva";
            var start = name.length() + 3;
            turn.protect(name + " e " + other, MISS, List.of(IdentityBinding.person(0, name.length(), "first"),
                    IdentityBinding.person(start, start + other.length(), "second")));
            turn.commit();
            var first = context.personToken("first");
            var second = context.personToken("second");
            try (var next = context.begin()) {
                var result = next.protect("João", MISS, List.of());
                next.commit();
                assertThat(context.snapshot().mentions().get(result).candidates()).containsExactlyInAnyOrder(first, second);
            }
            try (var injected = context.begin()) {
                assertThatThrownBy(() -> injected.protect("João " + first, MISS, List.of()))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(first);
            }
            assertThat(context.snapshot().mentions()).hasSize(1);
        }
    }

    @Test
    void aTwoDigitCompoundDoesNotMatchInsideADifferentNumber() {
        try (var context = new Conversation(); var turn = context.begin()) {
            var code = turn.protect("42", text -> List.of(new Detector.Hit("ID", 0, 1),
                    new Detector.Hit("ID", 1, 2)), List.of());
            turn.commit();
            try (var next = context.begin()) {
                assertThat(next.protect("42 at 19:42 in 2042", MISS, List.of()))
                        .isEqualTo(code + " at 19:42 in 2042");
            }
        }
    }

    @Test
    void sharingAnAddressWithAHomonymRequiresAnExplicitCommittedLink() {
        try (var context = new Conversation(); var turn = context.begin()) {
            var email = "Ana@example.org";
            var text = "Ana Ana " + email;
            turn.protect(text, Detector.baseline(), List.of(IdentityBinding.person(0, 3, "a"),
                    IdentityBinding.person(4, 7, "b"),
                    IdentityBinding.attribute("EMAIL", 8, text.length(), "a", "USES")));
            turn.commit();
            var token = context.referencesFor("EMAIL", email).iterator().next();
            var first = new Scope.Edge(context.personToken("a"), "USES", token);
            var second = new Scope.Edge(context.personToken("b"), "USES", token);
            var share = List.of(IdentityBinding.attribute("EMAIL", 0, email.length(), "b", "USES"));
            try (var draft = context.begin()) {
                assertThat(draft.protect(email, MISS, share)).isEqualTo(token);
            }
            try (var inferred = context.begin()) {
                assertThat(inferred.protect(email, MISS, List.of())).isEqualTo(token);
                inferred.commit();
            }
            assertThat(context.snapshot().edges()).containsExactly(first);
            assertThat(context.snapshot().mentions()).isEmpty();
            try (var explicit = context.begin()) {
                assertThat(explicit.protect(email, MISS, share)).isEqualTo(token);
                explicit.commit();
            }
            assertThat(context.snapshot().edges()).containsExactlyInAnyOrder(first, second);
        }
    }
}

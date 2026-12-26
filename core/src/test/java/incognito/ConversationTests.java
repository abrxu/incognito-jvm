package incognito;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationTests {

    private static final Detector MISS = ignored -> List.of();
    private static final String NAMES = "João Silva e João Pereira";
    private static final List<IdentityBinding> PEOPLE = List.of(
            IdentityBinding.person(0, 10, "a"), IdentityBinding.person(13, 25, "b"));

    private String commit(Conversation context, String text, List<IdentityBinding> bindings) {
        try (var turn = context.begin()) {
            var result = turn.protect(text, MISS, bindings);
            turn.commit();
            return result;
        }
    }

    @Test
    void resolvesOneMentionLocallyWithoutChangingHistoryOrSubsequentMentions() {
        try (var context = new Conversation()) {
            var initial = commit(context, NAMES, PEOPLE);
            var first = context.personToken("a");
            var second = context.personToken("b");
            assertThat(initial).isEqualTo(first + " e " + second);
            assertThat(commit(context, NAMES, PEOPLE)).isEqualTo(initial);
            var mention = commit(context, "João", List.of());
            var before = context.snapshot();
            assertThat(before.mentions().get(mention).candidates()).containsExactlyInAnyOrder(first, second);
            context.confirmByApplicationId(mention, "b");
            assertThat(before.mentions().get(mention).resolved()).isEmpty();
            assertThat(context.snapshot().mentions().get(mention).resolved()).contains(second);
            var next = commit(context, "João", List.of());
            assertThat(next).isNotEqualTo(mention);
            assertThat(context.snapshot().mentions().get(next).resolved()).isEmpty();
            assertThat(context.history()).containsExactly(initial, initial, mention, next);
            assertThat(context.restore(mention, Set.of(mention))).isEqualTo("João");
            assertThatThrownBy(() -> context.restore(second, Set.of(mention))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void separatesHomonymsAndPreservesEachAliasVerbatim() {
        try (var context = new Conversation()) {
            var familiar = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "one")));
            var other = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "two")));
            assertThat(familiar).isNotEqualTo(other);
            var pending = commit(context, "Ana", List.of());
            assertThat(context.snapshot().mentions().get(pending).candidates())
                    .containsExactlyInAnyOrder(familiar, other);
            var alias = commit(context, "Ana Lima", List.of(IdentityBinding.person(0, 8, "one")));
            assertThat(context.snapshot().edges()).contains(new Scope.Edge(alias, "ALIAS_OF", familiar));
            assertThat(context.restore(alias, Set.of(alias))).isEqualTo("Ana Lima");
            var lexicalAlias = commit(context, "Ana Lima", List.of());
            assertThat(lexicalAlias).isNotEqualTo(alias);
            assertThat(commit(context, "Ana Lima", List.of())).isEqualTo(lexicalAlias);
        }
    }

    @Test
    void allowsSharedAttributesAndExplicitCorrectionsWithoutGuessingOwnership() {
        try (var context = new Conversation()) {
            commit(context, NAMES, PEOPLE);
            var first = context.personToken("a");
            var second = context.personToken("b");
            var phone = commit(context, "123456", List.of(
                    IdentityBinding.attribute("PHONE", 0, 6, "a", "USES"),
                    IdentityBinding.attribute("PHONE", 0, 6, "b", "USES")));
            assertThat(context.snapshot().edges()).hasSize(2);
            context.unlink(first, "USES", phone);
            assertThat(commit(context, "123456", List.of())).isEqualTo(phone);
            assertThat(context.snapshot().edges()).containsExactly(new Scope.Edge(second, "USES", phone));
            context.link(first, "PREVIOUSLY_USED", phone);
            assertThat(context.snapshot().edges()).hasSize(2);
        }
    }

    private String rentSharedLocker(Conversation context) {
        return commit(context, "L01", List.of(
                IdentityBinding.attribute("LOCKER", 0, 3, "a", "RENTS"),
                IdentityBinding.attribute("LOCKER", 0, 3, "b", "RENTS")));
    }

    @Test
    void replacesOnlyTheSpecifiedLockerRentalAndKeepsEarlierTokensRestorable() {
        try (var context = new Conversation()) {
            var names = commit(context, NAMES, PEOPLE);
            var first = context.personToken("a");
            var second = context.personToken("b");
            var shared = rentSharedLocker(context);
            context.link(first, "MANAGES", shared);
            var other = commit(context, "L02", List.of(IdentityBinding.attribute("LOCKER", 0, 3, "a", "RENTS")));
            var replacement = commit(context, "L03", List.of(
                    IdentityBinding.replacing("LOCKER", 0, 3, "a", "RENTS", shared)));

            assertThat(context.history()).containsExactly(names, shared, other, replacement);
            assertThat(context.restore(shared, Set.of(shared))).isEqualTo("L01");
            assertThat(context.restore(replacement, Set.of(replacement))).isEqualTo("L03");
            assertThat(commit(context, "L01", List.of())).isEqualTo(shared);
            assertThat(context.snapshot().edges()).containsExactlyInAnyOrder(
                    new Scope.Edge(first, "RENTS", replacement), new Scope.Edge(first, "RENTS", other),
                    new Scope.Edge(first, "MANAGES", shared), new Scope.Edge(second, "RENTS", shared));
        }
    }

    @Test
    void aMissingOrStaleEdgeRollsBackEveryCorrectionInTheTurn() {
        try (var context = new Conversation()) {
            commit(context, NAMES, PEOPLE);
            var shared = rentSharedLocker(context);
            var current = commit(context, "L02", List.of(
                    IdentityBinding.replacing("LOCKER", 0, 3, "a", "RENTS", shared)));
            var graph = context.snapshot();
            var history = context.history();
            var valid = IdentityBinding.replacing("LOCKER", 0, 3, "b", "RENTS", shared);
            for (var invalid : List.of(
                    IdentityBinding.replacing("LOCKER", 4, 7, "a", "RENTS", shared),
                    IdentityBinding.replacing("LOCKER", 4, 7, "a", "MANAGES", current))) {
                assertThatThrownBy(() -> commit(context, "L03 L04", List.of(valid, invalid)))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(context.snapshot()).isEqualTo(graph);
                assertThat(context.history()).isEqualTo(history);
                assertThat(context.referencesFor("LOCKER", "L03")).isEmpty();
                assertThat(context.referencesFor("LOCKER", "L04")).isEmpty();
            }
        }
    }

    @Test
    void aCorrectionCannotAlsoReassertTheReplacedLinkInEitherOrder() {
        try (var context = new Conversation()) {
            commit(context, NAMES, PEOPLE);
            var shared = rentSharedLocker(context);
            var previous = context.snapshot();
            var correction = IdentityBinding.replacing("LOCKER", 4, 7, "a", "RENTS", shared);
            var keep = IdentityBinding.attribute("LOCKER", 0, 3, "a", "RENTS");
            assertThat(correction.toString()).doesNotContain(shared);
            for (var bindings : List.of(List.of(correction, keep), List.of(keep, correction))) {
                assertThatThrownBy(() -> commit(context, "L01 L02", bindings)).isInstanceOf(IllegalArgumentException.class);
                assertThat(context.snapshot()).isEqualTo(previous);
            }
        }
    }

    @Test
    void trustedNumericSegmentsProtectRepeatsAndBlockUnsafeHistory() {
        Detector wrong = text -> List.of(new Detector.Hit("PHONE", 0, 2), new Detector.Hit("PHONE", 3, 5));
        Detector nested = text -> List.of(new Detector.Hit("PHONE", 1, 2));
        for (var detector : List.of(MISS, wrong, nested)) {
            try (var context = new Conversation()) {
                commit(context, NAMES, PEOPLE);
                try (var turn = context.begin()) {
                    turn.protect("12/45 a@example.org", Detector.baseline(), List.of());
                    turn.commit();
                }
                String protectedParts;
                try (var turn = context.begin()) {
                    protectedParts = turn.protect("12/45", detector, List.of(
                            IdentityBinding.attribute("DOCUMENT", 0, 2, "a", "USES"),
                            IdentityBinding.attribute("DOCUMENT", 0, 2, "b", "USES"),
                            IdentityBinding.attribute("DOCUMENT", 3, 5, "b", "USES")));
                    assertThatThrownBy(() -> turn.replay(1, Conversation.HistoryView.AS_RECORDED))
                            .isInstanceOf(IllegalStateException.class);
                    turn.commit();
                }
                assertThat(commit(context, "Again 12/45", List.of())).isEqualTo("Again " + protectedParts);
                assertThatThrownBy(() -> commit(context, "12/99", List.of()))
                        .isInstanceOf(Conversation.NoDetectionsException.class);
            }
        }
    }

    @Test
    void repeatedFirstNamesFromDistinctLexicalNamesNeverCreateIdentities() {
        try (var context = new Conversation()) {
            for (String name : List.of("Lina Dantas", "Lina Miranda")) {
                try (var turn = context.begin()) {
                    turn.protect(name, text -> List.of(new Detector.Hit("PERSON", 0, text.length())), List.of());
                    turn.commit();
                }
            }
            var output = commit(context, "Lina e Linara", List.of());
            assertThat(output).startsWith("<PERSON:").endsWith("> e Linara");
            assertThat(context.snapshot().edges()).isEmpty();
            assertThat(context.snapshot().mentions()).isEmpty();
        }
    }

    @Test
    void requiresAPreviousTokenOfTheSameAttributeType() {
        try (var scope = new Scope()) {
            var key = scope.issue("KEY", "K01");
            assertThatThrownBy(() -> IdentityBinding.replacing("LOCKER", 0, 3, "a", "RENTS", key))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(key);
            assertThatThrownBy(() -> IdentityBinding.replacing("LOCKER", 0, 3, "a", "RENTS", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aSupersededGuessCannotChangeLaterHomonymsOrSharedReferences() {
        try (var context = new Conversation()) {
            String name = "Ana Vale";
            Detector wrong = text -> List.of(new Detector.Hit("ADDRESS", 0, text.length()));
            for (String owner : List.of("a", "b")) {
                try (var turn = context.begin()) {
                    turn.protect(name, wrong, List.of(IdentityBinding.person(0, name.length(), owner)));
                    turn.commit();
                }
            }
            String pending = commit(context, name, List.of());
            assertThat(context.snapshot().mentions()).containsKey(pending);
            assertThat(context.snapshot().mentions().get(pending).candidates())
                    .containsExactlyInAnyOrder(context.personToken("a"), context.personToken("b"));

            String shared;
            try (var turn = context.begin()) {
                shared = turn.protect("11900000000", Detector.baseline(), List.of(
                        IdentityBinding.attribute("DOCUMENT", 0, 11, "a", "USES"),
                        IdentityBinding.attribute("DOCUMENT", 0, 11, "b", "USES")));
                turn.commit();
            }
            assertThat(commit(context, "11900000000", List.of())).isEqualTo(shared);
        }
    }

    @Test
    void rollbackDiscardsAllDraftMappingsAndLinks() {
        try (var context = new Conversation()) {
            var a = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")));
            try (var turn = context.begin()) {
                var staged = turn.protect("abc", MISS, List.of(IdentityBinding.attribute("CODE", 0, 3, "a", "HAS")));
                assertThat(turn.history()).containsExactly(a);
                assertThat(context.history()).containsExactly(a);
                assertThat(context.snapshot().edges()).isEmpty();
                assertThatThrownBy(() -> context.restore(staged, Set.of(staged)))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(context::begin).isInstanceOf(IllegalStateException.class);
                assertThatThrownBy(() -> context.link(a, "LINK", a)).isInstanceOf(IllegalStateException.class);
            }
            assertThat(context.referencesFor("CODE", "abc")).isEmpty();
            assertThat(context.snapshot().edges()).isEmpty();
            assertThat(context.history()).containsExactly(a);
        }
    }

    @Test
    void rejectsCrossingAnchorsAndInvalidUnicodeBoundaries() {
        try (var context = new Conversation()) {
            var anchor = IdentityBinding.person(0, 3, "internal-private-id");
            assertThat(anchor.toString()).doesNotContain("internal-private-id");
            assertThatThrownBy(() -> context.begin().protect("Ana Lima", text ->
                    List.of(new Detector.Hit("PERSON", 0, 8)), List.of(anchor)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> commit(context, "😀", List.of(IdentityBinding.person(0, 1, "x"))))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(context.history()).isEmpty();
            assertThat(context.referencesFor("PERSON", "Ana")).isEmpty();
        }
    }

    @Test
    void limitsOnlyCommittedTurnsAndReferences() {
        try (var context = new Conversation(2, 1)) {
            assertThatThrownBy(() -> commit(context, NAMES, PEOPLE)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> commit(context, "No hits", List.of()))
                    .isInstanceOf(Conversation.NoDetectionsException.class);
            var token = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")));
            assertThatThrownBy(() -> commit(context, "Ana", List.of())).isInstanceOf(IllegalStateException.class);
            assertThat(commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")))).isEqualTo(token);
            assertThatThrownBy(context::begin).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void expiryInvalidatesPendingDispatchAndCommit() {
        var expired = new AtomicBoolean();
        try (var context = new Conversation(2, 2, expired::get); var turn = context.begin()) {
            turn.protect(NAMES, MISS, PEOPLE);
            expired.set(true);
            assertThatThrownBy(turn::checkActive).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(turn::commit).isInstanceOf(IllegalStateException.class);
            assertThat(context.isClosed()).isTrue();
            assertThatThrownBy(context::history).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void cancelledDetectorCannotWriteIntoNewTurn() throws Exception {
        var detecting = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var context = new Conversation(); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var turn = context.begin();
            var pending = executor.submit(() -> turn.protect(NAMES, text -> {
                detecting.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Detector timed out");
                    }
                }
                catch (InterruptedException interruption) {
                    throw new AssertionError(interruption);
                }
                return List.of();
            }, PEOPLE));
            try {
                assertThat(detecting.await(3, TimeUnit.SECONDS)).isTrue();
                turn.close();
                commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")));
            }
            finally {
                release.countDown();
            }
            assertThatThrownBy(() -> pending.get(3, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            assertThat(context.history()).containsExactly(context.personToken("a"));
            assertThat(context.referencesFor("PERSON", "João Silva")).isEmpty();
        }
    }

    @Test
    void aKnownNameInsideAnEmailDoesNotChangeItsTypeOrToken() {
        try (var context = new Conversation()) {
            var person = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")));
            var email = "Ana@example.org";
            try (var turn = context.begin()) {
                var protectedEmail = turn.protect(email, Detector.baseline(), List.of());
                assertThat(protectedEmail).startsWith("<EMAIL:");
                turn.commit();
                assertThat(commit(context, "Ana " + email, List.of())).startsWith("<PERSON:")
                        .doesNotContain(person).endsWith(" " + protectedEmail);
            }
        }
    }

    @Test
    void equalOriginalsWithDifferentTypesRequireEvidenceToSelectTheTypedToken() {
        try (var context = new Conversation()) {
            commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "a")));
            var phone = commit(context, "123456", List.of(IdentityBinding.attribute("PHONE", 0, 6, "a", "USES")));
            var code = commit(context, "123456", List.of(IdentityBinding.attribute("CODE", 0, 6, "a", "HAS")));
            assertThat(phone).isNotEqualTo(code);
            var ambiguous = commit(context, "123456", List.of());
            assertThat(ambiguous).startsWith("<SENSITIVE:");
            assertThat(commit(context, "123456", List.of())).isEqualTo(ambiguous);
            try (var turn = context.begin()) {
                assertThat(turn.protect("123456", text -> List.of(new Detector.Hit("PHONE", 0, 6)), List.of()))
                        .isEqualTo(phone);
            }
        }
    }

    @Test
    void isolatedDigitsSharedByPhoneAndCpfDoNotSelectAnOwner() {
        try (var context = new Conversation()) {
            commit(context, NAMES, PEOPLE);
            var digits = "11900000000";
            var binding = IdentityBinding.attribute("PHONE", 0, digits.length(), "a", "USES");
            var phone = commit(context, digits, List.of(binding));
            commit(context, digits, List.of(IdentityBinding.attribute("CPF", 0, digits.length(), "b", "HAS")));
            var trusted = context.snapshot();
            var neutral = commit(context, digits, List.of());
            assertThat(neutral).startsWith("<SENSITIVE:");
            try (var turn = context.begin()) {
                assertThat(turn.protect("  " + digits + " ", Detector.baseline(), List.of()))
                        .isEqualTo("  " + neutral + " ");
                turn.commit();
            }
            try (var turn = context.begin()) {
                assertThat(turn.protect(digits, Detector.baseline(), List.of(binding))).isEqualTo(phone);
                turn.commit();
            }
            assertThat(context.snapshot()).isEqualTo(trusted);
        }
    }

    @Test
    void validatesAllOffsetsBeforeIssuingTrustedReferences() {
        var state = new IdentityState();
        try (var scope = state.scope) {
            var name = IdentityBinding.person(2, 5, "one");
            var invalid = new Detector.Hit("ID", 0, 1);
            assertThatThrownBy(() -> state.protect("😀Ana", List.of(invalid), List.of(name), 10))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid detection").hasNoCause();
            assertThat(scope.referenceCount()).isZero();
            var attribute = IdentityBinding.attribute("ID", 1, 2, "one", "HAS");
            assertThatThrownBy(() -> state.protect("😀Ana", List.of(), List.of(name, attribute), 10))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid UTF-16 span").hasNoCause();
            assertThat(scope.referenceCount()).isZero();
        }
    }

    @Test
    void validatesEvenNestedInvalidDetectorHitsAndSanitizesDetectorFailures() {
        try (var context = new Conversation()) {
            var valid = new Detector.Hit("NAME", 0, 3);
            for (var invalid : List.of(new Detector.Hit("NAME", 1, 2), new Detector.Hit("bad", 0, 3),
                    new Detector.Hit("NAME", 1, 1), new Detector.Hit("NAME", -1, 2), new Detector.Hit("NAME", 1, 9))) {
                assertThatThrownBy(() -> context.begin().protect("😀A", text -> List.of(valid, invalid), List.of()))
                        .isInstanceOf(IllegalArgumentException.class);
            }
            assertThatThrownBy(() -> context.begin().protect("secret", text -> {
                throw new IllegalArgumentException(text);
            }, List.of())).hasMessageNotContaining("secret").hasNoCause();
            assertThat(context.history()).isEmpty();
        }
    }

    @Test
    void unboundNamesNeverInheritAnExistingTrustedIdentityOrItsEdges() {
        try (var context = new Conversation()) {
            var trusted = commit(context, "Ana Lima", List.of(IdentityBinding.person(0, 8, "one")));
            var attribute = commit(context, "987654", List.of(IdentityBinding.attribute("PHONE", 0, 6, "one", "USES")));
            var lexical = commit(context, "Ana Lima", List.of());
            assertThat(lexical).startsWith("<PERSON:").isNotEqualTo(trusted);
            assertThat(commit(context, "Ana Lima", List.of())).isEqualTo(lexical);
            assertThat(context.personToken("one")).isEqualTo(trusted);
            assertThat(context.snapshot().edges()).containsExactly(new Scope.Edge(trusted, "USES", attribute));
            assertThat(context.snapshot().mentions()).isEmpty();
            assertThatThrownBy(() -> context.restore(trusted, Set.of(lexical))).isInstanceOf(IllegalArgumentException.class);
            assertThat(context.referencesFor("PERSON", "Ana Lima")).containsExactlyInAnyOrder(trusted, lexical);
        }
    }

    @Test
    void laterBindingsDoNotRelabelEarlierLexicalReferences() {
        try (var context = new Conversation()) {
            String lexical;
            try (var turn = context.begin()) {
                lexical = turn.protect("Ana", text -> List.of(new Detector.Hit("PERSON", 0, 3)), List.of());
                turn.commit();
            }
            var bound = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "one")));
            assertThat(bound).isNotEqualTo(lexical);
            assertThat(commit(context, "Ana", List.of())).isEqualTo(lexical);
            var other = commit(context, "Ana", List.of(IdentityBinding.person(0, 3, "two")));
            var pending = commit(context, "Ana", List.of());
            assertThat(pending).isNotEqualTo(lexical);
            assertThat(context.snapshot().mentions().get(pending).candidates()).containsExactlyInAnyOrder(bound, other);
            assertThat(context.history()).containsExactly(lexical, bound, lexical, other, pending);
        }
    }

    @Test
    void detectsRepeatsBeforeAndAfterTheOnlyHitWithoutExpandingInsideOtherNames() {
        try (var context = new Conversation(2, 1); var turn = context.begin()) {
            var result = turn.protect("Ana e Ana, Ana! Anabela XAna Ana2", text ->
                    List.of(new Detector.Hit("PERSON", 6, 9)), List.of());
            turn.commit();
            var token = context.referencesFor("PERSON", "Ana").iterator().next();
            assertThat(result).isEqualTo(token + " e " + token + ", " + token + "! Anabela XAna Ana2");
            assertThat(commit(context, "Ana", List.of())).isEqualTo(token);
        }
    }

    @Test
    void preservesExplicitTypesWhileConflictingInferencesAndCrossingsStayProtected() {
        try (var context = new Conversation(); var turn = context.begin()) {
            var result = turn.protect("123 123 123 12345 345", text -> List.of(
                    new Detector.Hit("CODE", 0, 3), new Detector.Hit("PHONE", 4, 7),
                    new Detector.Hit("ZIP", 18, 21)), List.of());
            turn.commit();
            var tokens = result.split(" ");
            assertThat(tokens).hasSize(5);
            assertThat(tokens[0]).startsWith("<CODE:");
            assertThat(tokens[1]).startsWith("<PHONE:");
            assertThat(tokens[2]).startsWith("<SENSITIVE:");
            assertThat(tokens[3]).startsWith("<SENSITIVE:");
            assertThat(tokens[4]).startsWith("<ZIP:");
            assertThat(context.restore(result, Set.of(tokens))).isEqualTo("123 123 123 12345 345");
        }
    }

    @Test
    void replayDistinguishesSimilarUnicodeValuesAcrossManyKnownReferences() {
        try (var chat = new Conversation(3, 128)) {
            for (String code : List.of("🧪ÁB17", "🧪AB17")) {
                try (var turn = chat.begin()) {
                    turn.protect("desk@example.org / reference " + code + " is ready", Detector.baseline(), List.of());
                    turn.commit();
                }
            }
            var codes = new StringBuilder("🧪ÁB17");
            for (int i = 0; i < 100; i++) {
                codes.append(" REF-").append(i);
            }
            try (var turn = chat.begin()) {
                turn.protect(codes.toString(), Detector.pattern("CODE", Pattern.compile("\\S+")), List.of());
                for (var view : Conversation.HistoryView.values()) {
                    assertThat(turn.replay(1, view)).containsExactly(chat.history().getLast());
                    assertThatThrownBy(() -> turn.replay(2, view)).isInstanceOf(IllegalStateException.class)
                            .hasMessage("History contains an unprotected reference");
                }
            }
        }
    }

    @Test
    void replayChecksShortLiteralValuesRightUpToTokenBoundaries() {
        var marker = Detector.pattern("MARK", Pattern.compile("#"));
        for (var view : Conversation.HistoryView.values()) {
            try (var chat = new Conversation()) {
                for (String line : List.of("#17#", "#🧪#", "#João#", "#117#17/18#18-17#1#7#🧪X#Joãozinho#")) {
                    try (var turn = chat.begin()) {
                        turn.protect(line, marker, List.of());
                        turn.commit();
                    }
                }
                for (String value : List.of("17", "🧪", "João Lima")) {
                    try (var turn = chat.begin()) {
                        if (value.equals("João Lima")) {
                            turn.protect(value, MISS, List.of(IdentityBinding.person(0, value.length(), "a")));
                        } else {
                            turn.protect(value, text -> List.of(new Detector.Hit("CODE", 0, text.length())), List.of());
                        }
                        assertThat(turn.replay(1, view)).containsExactly(chat.history().getLast());
                        assertThatThrownBy(() -> turn.replay(4, view)).isInstanceOf(IllegalStateException.class)
                                .hasMessage("History contains an unprotected reference");
                    }
                }
            }
        }
    }

    @Test
    void replayChecksOnlyLiteralSegmentsAgainstStagedAndNestedValues() {
        var state = new IdentityState();
        try (var scope = state.scope) {
            var protectedName = state.protect("Ana Lima", List.of(), List.of(IdentityBinding.person(0, 8, "a")), 10);
            var protectedCode = state.protect("PERSON", List.of(
                    new Detector.Hit("CODE", 0, 6), new Detector.Hit("PART", 0, 3)), List.of(), 10);
            state.checkReplay(List.of());
            var safe = protectedName + " Anabela " + protectedCode;
            state.checkReplay(List.of(safe, "A" + protectedCode + "na"));
            for (var literal : List.of("Ana", "Ana Lima", "PERSON", "PER")) {
                for (var message : List.of(literal + protectedName, protectedName + literal,
                        protectedName + literal + protectedCode)) {
                    assertThatThrownBy(() -> state.checkReplay(List.of(safe, message, safe))).isInstanceOf(IllegalStateException.class)
                            .hasMessage("History contains an unprotected reference").hasNoCause();
                }
            }
        }
    }

    @Test
    void doesNotPropagateIsolatedSeparatorsIntoUnrelatedSentences() {
        try (var context = new Conversation()) {
            try (var turn = context.begin()) {
                var original = turn.protect("AB/42", text -> List.of(new Detector.Hit("REFERENCE", 0, 2),
                        new Detector.Hit("REFERENCE", 2, 3), new Detector.Hit("REFERENCE", 3, 5)), List.of());
                assertThat(original).doesNotContain("/");
                turn.commit();
            }
            assertThat(commit(context, "and/or AB", List.of())).startsWith("and/or <REFERENCE:");
        }
    }
}

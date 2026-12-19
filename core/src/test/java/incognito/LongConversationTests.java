package incognito;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LongConversationTests {

    private static final Detector RULES = DetectionProfile.PERFORMANCE.detector(null);
    private static final String DOCUMENT = "TX-78192";

    @Test
    void keepsCorrectionsAndConfirmedReplayLocalAcrossOneHundredTurns() {
        try (var first = new Conversation(100, 64); var second = new Conversation(100, 64)) {
            var firstDocument = exercise(first, "a");
            var secondDocument = exercise(second, "b");
            assertThat(firstDocument).isNotEqualTo(secondDocument);
            assertThrows(IllegalArgumentException.class, () -> second.restore(firstDocument, Set.of(firstDocument)));
            assertThat(first.restore(firstDocument, Set.of(firstDocument))).isEqualTo(DOCUMENT);
        }
    }

    @Test
    void checksEverySelectedHistoryPositionWhenTheCurrentTurnIntroducesAName() {
        for (var view : Conversation.HistoryView.values()) {
            for (int distance = 1; distance <= 21; distance++) {
                try (var chat = new Conversation()) {
                    for (int i = 21; i > 0; i--) {
                        commit(chat, (i == distance ? "File for Alice at " : "File at ") + "help@example.org");
                    }
                    var history = chat.history();
                    try (var turn = chat.begin()) {
                        turn.protect("Alice Costa", RULES, List.of(IdentityBinding.person(0, 11, "a")));
                        for (int window : List.of(0, 4, 20, 100)) {
                            if (distance <= window) {
                                var failure = assertThrows(IllegalStateException.class, () -> turn.replay(window, view));
                                assertThat(failure).hasMessage("History contains an unprotected reference");
                            }
                            else {
                                assertThat(turn.replay(window, view)).isEqualTo(history.subList(Math.max(0, 21 - window), 21));
                            }
                        }
                    }
                    assertThat(chat.history()).isEqualTo(history);
                    assertThat(chat.referencesFor("PERSON", "Alice Costa")).isEmpty();
                }
            }
        }
    }

    private static String exercise(Conversation chat, String initialOwner) {
        var a = commit(chat, "Noa Luz", IdentityBinding.person(0, 7, "a"));
        var b = commit(chat, "Noa Rey", IdentityBinding.person(0, 7, "b"));
        var alias = commit(chat, "N. Luz", IdentityBinding.person(0, 6, "a"));
        var shared = commit(chat, DOCUMENT,
                IdentityBinding.attribute("DOCUMENT", 0, DOCUMENT.length(), "a", "USES"),
                IdentityBinding.attribute("DOCUMENT", 0, DOCUMENT.length(), "b", "USES"));
        var aliasEdge = new Scope.Edge(alias, "ALIAS_OF", a);
        var sharedEdges = Set.of(aliasEdge, new Scope.Edge(a, "USES", shared), new Scope.Edge(b, "USES", shared));
        var projected = new ArrayList<>(chat.history());
        String owner = initialOwner;
        for (int round = 0; round < 24; round++) {
            var other = owner.equals("a") ? "b" : "a";
            var mention = commit(chat, "Noa");
            var pending = chat.snapshot().mentions().get(mention);
            assertThat(pending.candidates()).containsExactlyInAnyOrder(a, b);
            assertThat(pending.resolved()).isEmpty();
            chat.confirmByApplicationId(mention, owner);
            projected.add(chat.personToken(owner));

            var replacement = "TX-" + (90000 + round);
            var correction = IdentityBinding.replacing("DOCUMENT", 0, replacement.length(), owner, "USES", shared);
            var recorded = chat.history();
            String discarded;
            try (var draft = chat.begin()) {
                discarded = draft.protect(replacement, RULES, List.of(correction));
                assertThat(draft.replay(4, Conversation.HistoryView.AS_RECORDED))
                        .isEqualTo(recorded.subList(recorded.size() - 4, recorded.size()));
                assertThat(draft.replay(20, Conversation.HistoryView.CONFIRMED_REFERENCES))
                        .isEqualTo(projected.subList(Math.max(0, projected.size() - 20), projected.size()));
            }
            assertThat(chat.history()).isEqualTo(recorded);
            assertThat(chat.snapshot().edges()).isEqualTo(sharedEdges);
            assertThat(chat.referencesFor("DOCUMENT", replacement)).isEmpty();
            var updated = commit(chat, replacement, correction);
            assertThat(updated).isNotEqualTo(discarded);
            assertThrows(IllegalArgumentException.class, () -> chat.restore(discarded, Set.of(discarded)));
            assertThat(commit(chat, DOCUMENT)).isEqualTo(shared);
            assertThat(chat.snapshot().edges()).containsExactlyInAnyOrder(aliasEdge,
                    new Scope.Edge(chat.personToken(owner), "USES", updated),
                    new Scope.Edge(chat.personToken(other), "USES", shared));
            assertThat(commit(chat, DOCUMENT,
                    IdentityBinding.replacing("DOCUMENT", 0, DOCUMENT.length(), owner, "USES", updated))).isEqualTo(shared);
            assertThat(chat.snapshot().edges()).isEqualTo(sharedEdges);
            projected.addAll(List.of(updated, shared, shared));
            owner = other;
        }
        assertThat(chat.history()).hasSize(100);
        assertThat(chat.snapshot().mentions()).hasSize(24);
        assertThat(chat.restore(alias, Set.of(alias))).isEqualTo("N. Luz");
        assertThrows(IllegalStateException.class, chat::begin);
        return shared;
    }

    private static String commit(Conversation chat, String value, IdentityBinding... bindings) {
        try (var turn = chat.begin()) {
            var result = turn.protect(value, RULES, List.of(bindings));
            turn.commit();
            return result;
        }
    }
}

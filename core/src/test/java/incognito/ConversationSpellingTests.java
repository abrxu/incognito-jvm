package incognito;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationSpellingTests {

    private static final Detector RULES = DetectionProfile.PERFORMANCE.detector(null);

    @ParameterizedTest
    @ValueSource(strings = {"J O A O", "J O Ã O", "J.O.A.O", "Jo\u200Bão", "jOaO"})
    void normalizedSpellingsCanProposeCandidatesWithoutMergingOrGrantingDisclosure(String spelling) {
        try (var conversation = new Conversation()) {
            try (var turn = conversation.begin()) {
                turn.protect("João Silva e Joao Pereira", RULES, List.of(
                        IdentityBinding.person(0, 10, "first"), IdentityBinding.person(13, 25, "second")));
                turn.commit();
            }
            var first = conversation.personToken("first");
            var second = conversation.personToken("second");
            String pending;
            try (var turn = conversation.begin()) {
                pending = turn.protect(spelling, RULES, List.of());
                turn.commit();
            }
            assertThat(conversation.snapshot().mentions()).containsKey(pending);
            var mention = conversation.snapshot().mentions().get(pending);
            assertThat(mention.candidates()).containsExactlyInAnyOrder(first, second);
            assertThat(mention.resolved()).isEmpty();
            conversation.confirmByApplicationId(pending, "second");
            try (var turn = conversation.begin()) {
                turn.protect("Confira " + spelling, RULES, List.of());
                assertThat(turn.replay(1, Conversation.HistoryView.CONFIRMED_REFERENCES)).containsExactly(second);
            }
            assertThat(conversation.history().getLast()).isEqualTo(pending);
            assertThat(conversation.restore(pending, Set.of(pending))).isEqualTo(spelling);
            assertThatThrownBy(() -> conversation.restore(second, Set.of(pending))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void neverAutoLinksOneSimilarCandidate() {
        try (var conversation = new Conversation()) {
            try (var turn = conversation.begin()) {
                turn.protect("John Bell", RULES, List.of(IdentityBinding.person(0, 9, "person")));
                turn.commit();
            }
            try (var turn = conversation.begin()) {
                var token = turn.protect("J O H N", RULES, List.of());
                turn.commit();
                assertThat(token).isNotEqualTo(conversation.personToken("person"));
                assertThat(conversation.restore(token, Set.of(token))).isEqualTo("J O H N");
                assertThat(conversation.snapshot().mentions()).isEmpty();
                assertThat(conversation.snapshot().edges()).isEmpty();
            }
        }
    }
}

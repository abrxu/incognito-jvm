package incognito;

import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ApplicationIdTests {
    private final Scope scope = new Scope();
    private final String silva = scope.issue("PERSON", "João Silva");
    private final String pereira = scope.issue("PERSON", "João Pereira");
    private final String mention = scope.pending("PERSON", "João", Set.of(silva, pereira));

    @AfterEach
    void closeScope() {
        scope.close();
    }

    @Test
    void laterEvidenceResolvesOnlyTheSelectedMentionAndGrantsNoAccess() {
        var another = scope.pending("PERSON", "João", Set.of(silva, pereira));
        var document = scope.issue("DOCUMENT", "12345678");
        scope.link(mention, "PRESENTED", document);
        var before = scope.snapshot();

        scope.registerApplicationId(pereira, "crm:42");
        assertThat(scope.snapshot()).isEqualTo(before);
        scope.confirmByApplicationId(mention, "crm:42");

        var after = scope.snapshot();
        assertThat(before.mentions().get(mention).resolved()).isEmpty();
        assertThat(after.mentions().get(mention).resolved()).contains(pereira);
        assertThat(after.mentions().get(another).resolved()).isEmpty();
        assertThat(after.edges()).isEqualTo(before.edges());
        assertThat(after.toString()).doesNotContain("crm:42", "João");
        assertThat(scope.restore(mention, Set.of(mention))).isEqualTo("João");
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(pereira, Set.of(mention)));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.restore(mention, Set.of(pereira)));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.confirmByApplicationId(mention, "crm:42"));
    }

    @Test
    void rejectsNamesAndIdsOutsideTheCandidateSet() {
        var outsider = scope.issue("PERSON", "João Pereira");
        scope.registerApplicationId(outsider, "crm:42");
        scope.registerApplicationId(silva, "crm:01");
        for (var value : Set.of("João", "João Silva", "crm:42", "CRM:01", "crm:1")) {
            assertThatIllegalArgumentException().isThrownBy(() -> scope.confirmByApplicationId(mention, value))
                    .withMessageNotContaining(value);
        }
        assertThat(scope.snapshot().mentions().get(mention).resolved()).isEmpty();
    }

    @Test
    void bindingIsIdempotentAndCannotBeReassigned() {
        scope.registerApplicationId(silva, "crm:42");
        scope.registerApplicationId(silva, "crm:42");
        assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(pereira, "crm:42"));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(silva, "crm:43"));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(mention, "crm:44"));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(pereira, " "));
        assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(pereira, silva));
        scope.confirmByApplicationId(mention, "crm:42");
        assertThat(scope.snapshot().mentions().get(mention).resolved()).contains(silva);
    }

    @Test
    void applicationIdsAreLocalToAnOpenScope() {
        try (var other = new Scope()) {
            var foreign = other.issue("PERSON", "João Silva");
            other.registerApplicationId(foreign, "crm:42");
            assertThatIllegalArgumentException().isThrownBy(() -> scope.registerApplicationId(foreign, "crm:42"));
            assertThatIllegalArgumentException().isThrownBy(() -> scope.confirmByApplicationId(mention, "crm:42"));
        }
        scope.registerApplicationId(silva, "crm:42");
        scope.close();
        assertThatIllegalStateException().isThrownBy(() -> scope.confirmByApplicationId(mention, "crm:42"));
        assertThatIllegalStateException().isThrownBy(() -> scope.registerApplicationId(silva, "crm:42"));
    }
}

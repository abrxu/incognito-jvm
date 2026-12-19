package incognito;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelProviderTests {
    private record Provider(String name, Function<String, Detector> factory) implements ModelProvider {
        public Detector detector(String model) {
            return factory.apply(model);
        }
    }

    private final ModelProvider unused = new Provider("unused", model -> {
        throw new AssertionError("Unexpected model initialization");
    });

    @Test
    void forwardsTheExactModelNameToOnlyTheSelectedProvider() {
        Detector detector = Detector.baseline();
        var provider = new Provider("local", model -> {
            assertThat(model).isEqualTo("company/PII:v2");
            return detector;
        });
        assertThat(ModelProvider.select(List.of(unused, provider), "local", "company/PII:v2")).isSameAs(detector);
    }

    @Test
    void rejectsAmbiguousOrMissingProvidersBeforeOpeningAnyDetector() {
        assertThatThrownBy(() -> ModelProvider.select(List.of(unused, unused), "unused", "pii"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Multiple");
        assertThatThrownBy(() -> ModelProvider.select(List.of(unused), "other", "pii"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("No ModelProvider");
        assertThatThrownBy(() -> ModelProvider.select(List.of(unused), "unused", " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModelProvider.select(List.of(unused), null, "pii"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverFallsBackToRulesIfTheProviderCannotSupplyTheModel() {
        var empty = new Provider("empty", model -> null);
        assertThatThrownBy(() -> ModelProvider.select(List.of(empty), "empty", "pii"))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("Detector");
    }
}

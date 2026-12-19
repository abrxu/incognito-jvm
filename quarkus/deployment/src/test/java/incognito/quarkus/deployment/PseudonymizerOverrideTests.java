package incognito.quarkus.deployment;

import incognito.Detector;
import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class PseudonymizerOverrideTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(ApplicationPseudonymizer.class))
            .overrideConfigKey("quarkus.incognito.profile", "balanced");

    @Singleton
    static class ApplicationPseudonymizer {
        int creations;

        @Produces
        Pseudonymizer create() {
            creations++;
            return (scope, text) -> scope.detectAndProtect(text, Detector.baseline());
        }
    }

    @Inject
    ApplicationPseudonymizer producer;

    @Inject
    Instance<Pseudonymizer> pseudonymizer;

    @Test
    void skipsDefaultStartupValidationWhenTheApplicationProvidesItsOwnPseudonymizer() {
        assertThat(producer.creations).isZero();
        try (var scope = new Scope()) {
            assertThat(pseudonymizer.get().protect(scope, "demo@example.org").tokens()).hasSize(1);
        }
        assertThat(producer.creations).isOne();
    }
}

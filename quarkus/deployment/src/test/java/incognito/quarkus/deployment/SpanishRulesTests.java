package incognito.quarkus.deployment;

import java.util.Set;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishRulesTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(LocalDetector.class))
            .overrideConfigKey("quarkus.incognito.profile", "strict")
            .overrideConfigKey("quarkus.incognito.spanish.enabled", "true");

    @Singleton
    static class LocalDetector {
        @Produces
        Detector references() {
            return Detector.pattern("REFERENCE", Pattern.compile("[0-9]{8}"));
        }
    }

    @Inject
    Pseudonymizer pseudonymizer;

    @Test
    void protectsTheWholeDocumentWhenTheApplicationDetectorOnlyMatchesItsDigits() {
        try (var scope = new Scope()) {
            var result = pseudonymizer.protect(scope, "DNI: 12345678Z");
            assertThat(result.tokens()).hasSize(1);
            assertThat(result.text()).matches("DNI: <SENSITIVE:[0-9a-f]{32}>");
            assertThat(scope.restore(result.text(), Set.copyOf(result.tokens()))).isEqualTo("DNI: 12345678Z");
        }
    }
}

package incognito.quarkus.deployment;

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

class BalancedProfileTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(LocalDetector.class))
            .overrideConfigKey("quarkus.incognito.profile", "balanced");

    @Singleton
    static class LocalDetector {
        @Produces
        Detector projects() {
            return Detector.pattern("PROJECT", Pattern.compile("Bluebird"));
        }
    }

    @Inject
    Pseudonymizer pseudonymizer;

    @Test
    void leavesSpanishRulesOffByDefault() {
        try (var scope = new Scope()) {
            var result = pseudonymizer.protect(scope, "DNI: 12345678Z");
            assertThat(result.tokens()).isEmpty();
            assertThat(result.text()).isEqualTo("DNI: 12345678Z");
        }
    }

    @Test
    void combinesTheApplicationDetectorWithBuiltInRules() {
        try (var scope = new Scope()) {
            var result = pseudonymizer.protect(scope, "Send Bluebird to demo@example.org.");
            assertThat(result.text()).matches("Send <PROJECT:[0-9a-f]{32}> to <EMAIL:[0-9a-f]{32}>[.]");
        }
    }
}

package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class MissingDetectorTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.incognito.spanish.enabled", "true")
            .overrideConfigKey("quarkus.incognito.profile", "balanced")
            .assertException(failure -> assertThat(failure)
                    .hasStackTraceContaining("quarkus.incognito.profile=balanced requires an incognito.Detector bean"));

    @Test
    void rejectsMissingDetectorAtStartupEvenWithoutAnInjectionPoint() {
        fail("The balanced profile must not silently fall back to built-in rules.");
    }
}

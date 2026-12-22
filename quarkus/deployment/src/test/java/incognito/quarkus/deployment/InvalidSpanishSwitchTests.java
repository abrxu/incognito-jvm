package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class InvalidSpanishSwitchTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.incognito.spanish.enabled", "ture")
            .assertException(failure -> assertThat(failure).hasStackTraceContaining("quarkus.incognito.spanish.enabled"));

    @Test
    void aTypoCannotDisableSpanishRules() {
        fail("The application should reject the misspelled switch at startup.");
    }
}

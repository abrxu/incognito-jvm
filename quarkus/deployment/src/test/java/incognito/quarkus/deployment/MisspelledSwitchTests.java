package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class MisspelledSwitchTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(UnexpectedRule.class))
            .overrideConfigKey("quarkus.incognito.spanish.enable", "true")
            .assertException(failure -> assertThat(failure)
                    .hasStackTraceContaining("Use quarkus.incognito.spanish.enabled"));

    @Test
    void suggestsTheCorrectKeyAtStartup() {
        fail("The application should reject the misspelled key at startup.");
    }
}

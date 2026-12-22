package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class InvalidRuleTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(UnexpectedRule.class))
            .overrideConfigKey("quarkus.incognito.rules[0].type", "TICKET")
            .overrideConfigKey("quarkus.incognito.rules[0].pattern", "[")
            .assertException(failure -> assertThat(failure)
                    .hasStackTraceContaining("quarkus.incognito.rules[0].pattern must be a valid Java regular expression"));

    @Test
    void rejectsAnInvalidPatternBeforeCreatingApplicationRules() {
        fail("The application should reject the invalid pattern at startup.");
    }
}

package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class IncompleteModelTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.incognito.profile", "balanced")
            .overrideConfigKey("quarkus.incognito.model.provider", "company")
            .assertException(failure -> assertThat(failure).hasStackTraceContaining("quarkus.incognito.model.name"));

    @Test
    void requiresAnExplicitModelForTheProvider() {
        fail("A provider without a model name must fail startup.");
    }
}

package incognito.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class ConflictingModelTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withEmptyApplication()
            .overrideConfigKey("quarkus.incognito.profile", "strict")
            .overrideConfigKey("quarkus.incognito.model.provider", "company")
            .overrideConfigKey("quarkus.incognito.model.name", "projects-v2")
            .overrideConfigKey("quarkus.incognito.onnx.enabled", "true")
            .overrideConfigKey("quarkus.incognito.onnx.download-mode", "auto")
            .assertException(failure -> assertThat(failure)
                    .hasStackTraceContaining("quarkus.incognito.model.provider cannot be combined with quarkus.incognito.onnx"));

    @Test
    void rejectsConflictingSourcesBeforeLoadingTheOptionalModule() {
        fail("A named model and ONNX together must fail startup.");
    }
}

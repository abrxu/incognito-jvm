package incognito.boot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class IncognitoSwitchAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Consumer.class)
            .withClassLoader(new FilteredClassLoader("org.springframework.ai", "incognito.springai", "incognito.onnx"));

    @ParameterizedTest
    @ValueSource(strings = {"enabled", "advisor.enabled", "pseudonymization.enabled", "conversation.enabled",
            "metrics.enabled", "onnx.enabled"})
    void rejectsMalformedSwitchesWithoutOptionalDependencies(String suffix) {
        var key = "spring.incognito." + suffix;
        runner.withPropertyValues(key + "=UNEXPECTED")
                .run(context -> assertThat(context.getStartupFailure()).hasMessage(key + " must be true or false"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "on", "yes"})
    void rejectsValuesThatWouldSilentlySkipTheGuard(String value) {
        runner.withPropertyValues("spring.incognito.advisor.enabled=" + value)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("spring.incognito.advisor.enabled must be true or false"));
    }

    @Test
    void acceptsMixedCaseAndIgnoresOnnxMetricsUnlessOnnxIsEnabled() {
        var settings = runner.withPropertyValues("spring.incognito.enabled=TrUe",
                "spring.incognito.advisor.enabled=FALSE", "spring.incognito.pseudonymization.enabled=TRUE",
                "spring.incognito.profile=performance", "spring.incognito.onnx.metrics-enabled=unexpected");
        settings.run(context -> assertThat(context).hasSingleBean(Pseudonymizer.class));
        settings.withPropertyValues("spring.incognito.onnx.enabled=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("spring.incognito.onnx.metrics-enabled must be true or false"));
    }
}

package incognito.boot;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class IncognitoSwitchAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Consumer.class)
            .withClassLoader(new FilteredClassLoader("org.springframework.ai", "incognito.springai", "incognito.onnx"));

    @Test
    void rejectsStaleAdvisorOptInWhenTheSourceCannotEnumerateKeys() {
        var source = new PropertySource<>("external") {
            @Override
            public Object getProperty(String name) {
                return name.equals("spring.incognito.advisor.enabled") ? "true" : null;
            }
        };
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(source))
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace spring.incognito.* with incognito.*"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring.incognito.advisor.enabled=true", "spring.incognito.rules[0].type=private"})
    void rejectsStaleKeysEvenWhenTheNewPrefixIsPresent(String oldSetting) {
        runner.withPropertyValues(oldSetting, "incognito.profile=performance")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace spring.incognito.* with incognito.*"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"systemEnvironment", "external"})
    void rejectsStaleAdvisorOptInFromTheEnvironment(String sourceName) {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource(sourceName,
                                Map.of("SPRING_INCOGNITO_ADVISOR_ENABLED", "true"))))
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace spring.incognito.* with incognito.*"));
    }

    @Test
    void usesTheNewEnvironmentKeysAlongsideBuildInputsAndSpringSettings() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment",
                                Map.of("INCOGNITO_PSEUDONYMIZATION_ENABLED", "true", "INCOGNITO_PROFILE", "performance",
                                        "INCOGNITO_SPANISH_ENABLED", "TrUe"))))
                .withPropertyValues("incognito.setup.model=pii-br", "spring.main.banner-mode=off")
                .run(context -> {
                    assertThat(context).hasSingleBean(Pseudonymizer.class);
                    assertThat(context.getBean(DetectionConfiguration.Settings.class).spanish().enabled()).isTrue();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"enabled", "advisor.enabled", "pseudonymization.enabled", "conversation.enabled",
            "metrics.enabled", "spanish.enabled", "onnx.enabled"})
    void rejectsMalformedSwitchesWithoutOptionalDependencies(String suffix) {
        var key = "incognito." + suffix;
        runner.withPropertyValues(key + "=UNEXPECTED")
                .run(context -> assertThat(context.getStartupFailure()).hasMessage(key + " must be true or false"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "on", "yes"})
    void rejectsBooleanAliasesForTheGuardAndSpanishRules(String value) {
        for (String key : List.of("incognito.advisor.enabled", "incognito.spanish.enabled")) {
            runner.withPropertyValues(key + "=" + value)
                    .run(context -> assertThat(context.getStartupFailure()).hasMessage(key + " must be true or false"));
        }
    }

    @Test
    void acceptsMixedCaseAndIgnoresOnnxMetricsUnlessOnnxIsEnabled() {
        var settings = runner.withPropertyValues("incognito.enabled=TrUe",
                "incognito.advisor.enabled=FALSE", "incognito.pseudonymization.enabled=TRUE",
                "incognito.profile=performance", "incognito.onnx.metrics-enabled=unexpected");
        settings.run(context -> assertThat(context).hasSingleBean(Pseudonymizer.class));
        settings.withPropertyValues("incognito.onnx.enabled=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("incognito.onnx.metrics-enabled must be true or false"));
    }
}

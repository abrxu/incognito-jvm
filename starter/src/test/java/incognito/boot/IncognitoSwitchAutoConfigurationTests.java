package incognito.boot;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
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

    @ParameterizedTest
    @CsvSource({
            "spring.incognito.advisor.enabled, Replace spring.incognito.* with incognito.*",
            "incognito.advisor.enable, Replace incognito.advisor.enable with incognito.advisor.enabled"
    })
    void rejectsInvalidAdvisorKeysWhenTheSourceCannotEnumerateKeys(String key, String message) {
        var source = new PropertySource<>("external") {
            @Override
            public Object getProperty(String name) {
                return name.equals(key) ? "true" : null;
            }
        };
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(source))
                .run(context -> assertThat(context.getStartupFailure()).hasMessage(message));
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
    @CsvSource({"properties, advisor", "yml, spanish"})
    void rejectsMisspelledOptInsInApplicationFiles(String extension, String feature) {
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:/switches/application." + extension)
                .run(context -> assertThat(context.getStartupFailure()).hasMessage(
                        "Replace incognito.%s.enable with incognito.%s.enabled", feature, feature));
    }

    @ParameterizedTest
    @CsvSource({
            "INCOGNITO_ENABLE, incognito",
            "INCOGNITO_ADVISOR_ENABLE, incognito.advisor",
            "INCOGNITO_PSEUDONYMIZATION_ENABLE, incognito.pseudonymization",
            "INCOGNITO_SPANISH_ENABLE, incognito.spanish",
            "INCOGNITO_CONVERSATION_ENABLE, incognito.conversation",
            "INCOGNITO_METRICS_ENABLE, incognito.metrics",
            "INCOGNITO_ONNX_ENABLE, incognito.onnx"
    })
    void rejectsMisspelledEnvironmentKeysWithoutOptionalDependencies(String variable, String prefix) {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(variable, "true"))))
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace %s.enable with %s.enabled", prefix, prefix));
    }

    @Test
    void checksTheOnnxMetricsSpellingOnlyWhenOnnxIsActive() {
        var settings = runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("systemEnvironment",
                        Map.of("INCOGNITO_ONNX_METRICS_ENABLE", "not-for-logs"))));
        settings.run(context -> assertThat(context).hasNotFailed());
        settings.withPropertyValues("incognito.onnx.enabled=true")
                .run(context -> assertThat(context.getStartupFailure()).hasMessage(
                        "Replace incognito.onnx.metrics-enable with incognito.onnx.metrics-enabled"));
    }

    @Test
    void reportsOnlyTheKeysEvenWhenBothSpellingsArePresent() {
        runner.withPropertyValues("incognito.advisor.enable=${incognito.test.unset}", "incognito.advisor.enabled=false")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace incognito.advisor.enable with incognito.advisor.enabled"));
    }

    @Test
    void globalDisableSkipsFeatureTyposButKeepsTheLegacyPrefixCheck() {
        var disabled = runner.withPropertyValues("incognito.enabled=false", "incognito.advisor.enable=true",
                "incognito.spanish.enable=true", "incognito.pseudonymization.enabled=true");
        disabled.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class));
        disabled.withPropertyValues("spring.incognito.advisor.enabled=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessage("Replace spring.incognito.* with incognito.*"));
    }

    @Test
    void allowsCustomKeysAndResolvesPlaceholdersOnRecognizedSwitches() {
        runner.withPropertyValues("incognito.custom.enable=true", "incognito.advisor.custom.enable=true",
                        "incognito.pseudonymization.enabled=${incognito.custom.enable}", "incognito.profile=performance")
                .run(context -> assertThat(context).hasSingleBean(Pseudonymizer.class));
    }

    @Test
    void standaloneOnnxStillReportsItsMissingDependency() {
        runner.withPropertyValues("incognito.onnx.enabled=true", "incognito.onnx.metrics-enabled=true",
                        "incognito.setup.enable=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Add incognito-onnx before enabling incognito.onnx"));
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

package incognito.boot;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PseudonymizationAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Consumer.class);
    private final ApplicationContextRunner enabled = runner.withPropertyValues("spring.incognito.pseudonymization.enabled=true");

    @ParameterizedTest
    @ValueSource(strings = {"properties", "yml"})
    void loadsRulesFromApplicationConfigWithoutChatOrLocalModel(String extension) {
        runner.withClassLoader(new FilteredClassLoader("org.springframework.ai", "incognito.onnx"))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:/local/application." + extension)
                .run(context -> {
                    assertThat(context).hasSingleBean(Pseudonymizer.class)
                            .doesNotHaveBean(Detector.class).doesNotHaveBean(Scope.class);
                    var service = context.getBean(Pseudonymizer.class);
                    String input = "ID EMP-1234, demo@example.org, LOT-ABC. Keep XEMP-1234 and EMP-12345.";
                    try (var scope = new Scope()) {
                        var candidate = service.protect(scope, input);
                        assertThat(candidate.text()).matches("ID <BADGE:[0-9a-f]{32}>, <EMAIL:[0-9a-f]{32}>, "
                                + "<LOT:[0-9a-f]{32}>[.] Keep XEMP-1234 and EMP-12345[.]");
                        var allowed = Set.copyOf(candidate.tokens());
                        assertThat(scope.restore(candidate.text(), allowed)).isEqualTo(input);
                        try (var other = new Scope()) {
                            var another = service.protect(other, input);
                            assertThat(another.tokens()).doesNotContainAnyElementsOf(allowed);
                            assertThatThrownBy(() -> other.restore(candidate.text(), allowed))
                                    .isInstanceOf(IllegalArgumentException.class);
                        }
                    }
                });
    }

    @Test
    void requiresOptInAndHonorsGlobalSwitch() {
        runner.withPropertyValues("spring.incognito.rules[0].type=INVALID-KEY")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class));
        enabled.withPropertyValues("spring.incognito.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class));
    }

    @Test
    void applicationBeanTakesPrecedenceWithoutRequiringALocalDetector() {
        Pseudonymizer custom = (scope, text) -> scope.detectAndProtect(text, Detector.baseline());
        enabled.withBean(Pseudonymizer.class, () -> custom)
                .run(context -> assertThat(context.getBean(Pseudonymizer.class)).isSameAs(custom));
    }

    @Test
    void onlyRulesRunInPerformanceModeAndUnmatchedTextIsPreserved() {
        enabled.withPropertyValues("spring.incognito.profile=performance")
                .withBean(Detector.class, () -> text -> {
                    throw new AssertionError("Unexpected local inference");
                })
                .run(context -> {
                    try (var scope = new Scope()) {
                        var candidate = context.getBean(Pseudonymizer.class).protect(scope, "Keep this sentence.");
                        assertThat(candidate.text()).isEqualTo("Keep this sentence.");
                        assertThat(candidate.tokens()).isEmpty();
                    }
                });
    }

    @Test
    void usesThePrimaryLocalDetectorAlongsideConfiguredPatternsAndSpringRules() {
        var local = Detector.pattern("CUSTOM", Pattern.compile("ABC123"));
        enabled.withPropertyValues("spring.incognito.rules[0].type=BADGE",
                        "spring.incognito.rules[0].pattern=EMP-[0-9]{4}")
                .withBean("primary", Detector.class, () -> local, definition -> definition.setPrimary(true))
                .withBean("secondary", Detector.class, () -> text -> {
                    throw new AssertionError("Unexpected secondary detector");
                })
                .withBean(DetectionRule.class, () -> new DetectionRule(Detector.pattern("LOT", Pattern.compile("LOT-XYZ"))))
                .run(context -> {
                    assertThat(context.getBean(Detector.class)).isSameAs(local);
                    try (var scope = new Scope()) {
                        var candidate = context.getBean(Pseudonymizer.class).protect(scope, "ABC123 EMP-1234 LOT-XYZ");
                        assertThat(candidate.text()).matches("<CUSTOM:[0-9a-f]{32}> <BADGE:[0-9a-f]{32}> <LOT:[0-9a-f]{32}>");
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void additionalPatternsDoNotSatisfyTheLocalDetectorRequirement(String profile) {
        enabled.withPropertyValues("spring.incognito.profile=" + profile, "spring.incognito.rules[0].type=BADGE",
                        "spring.incognito.rules[0].pattern=EMP-[0-9]{4}")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("spring.incognito.profile=" + profile)
                        .hasMessageContaining("incognito.Detector"));
    }

    @Test
    void failsStartupOnIncompleteRulesInvalidTypesBadSyntaxOrEmptyMatches() {
        var rules = enabled.withPropertyValues("spring.incognito.profile=performance",
                "spring.incognito.rules[0].type=BADGE", "spring.incognito.rules[0].pattern=EMP-[0-9]{4}");
        for (var pair : List.of(List.of("bad-label", "LOT"), List.of("", "LOT"), List.of("LOT", ""),
                List.of("LOT", "PRIVATE-EXPRESSION["), List.of("LOT", "a*"))) {
            rules.withPropertyValues("spring.incognito.rules[1].type=" + pair.getFirst(),
                            "spring.incognito.rules[1].pattern=" + pair.getLast())
                    .run(context -> assertThat(context.getStartupFailure())
                            .rootCause().hasMessageContaining("spring.incognito.rules[1].")
                            .hasMessageNotContaining("PRIVATE-EXPRESSION"));
        }
        rules.withPropertyValues("spring.incognito.rules[1].type=LOT")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("spring.incognito.rules[1].pattern must be nonblank"));
    }
}

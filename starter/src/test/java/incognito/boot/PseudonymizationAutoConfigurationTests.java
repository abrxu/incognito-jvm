package incognito.boot;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.ModelProvider;
import incognito.Scope;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PseudonymizationAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Consumer.class);
    private final ApplicationContextRunner enabled = runner.withPropertyValues("incognito.pseudonymization.enabled=true");

    @ParameterizedTest
    @ValueSource(strings = {"properties", "yml"})
    void loadsRulesFromApplicationConfigWithoutChatOrLocalModel(String extension) {
        runner.withClassLoader(new FilteredClassLoader("org.springframework.ai", "incognito.onnx"))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:/local/application." + extension)
                .run(context -> {
                    assertThat(context).hasSingleBean(Pseudonymizer.class).hasSingleBean(DetectionPolicy.class)
                            .doesNotHaveBean(Detector.class).doesNotHaveBean(Scope.class);
                    var service = context.getBean(Pseudonymizer.class);
                    String input = "Me llamo Luz Niebla. DNI: 00000000Z. ID EMP-1234, demo@example.org, LOT-ABC. "
                            + "Keep XEMP-1234 and EMP-12345.";
                    try (var scope = new Scope()) {
                        var candidate = service.protect(scope, input);
                        assertThat(candidate.text()).matches("Me llamo <PERSON:[0-9a-f]{32}>[.] DNI: <DOCUMENT:[0-9a-f]{32}>[.] "
                                + "ID <BADGE:[0-9a-f]{32}>, <EMAIL:[0-9a-f]{32}>, "
                                + "<LOT:[0-9a-f]{32}>[.] Keep XEMP-1234 and EMP-12345[.]");
                        var name = candidate.tokens().getFirst();
                        assertThat(scope.restore(name, Set.of(name))).isEqualTo("Luz Niebla");
                        assertThatThrownBy(() -> scope.restore(candidate.text(), Set.of(name)))
                                .isInstanceOf(IllegalArgumentException.class);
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
    void spanishRulesRequireExplicitOptInAndDoNotEnableConsumers() {
        runner.withPropertyValues("incognito.spanish.enabled=true")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class)
                        .doesNotHaveBean("incognitoChatClientBuilder"));
        var rules = enabled.withPropertyValues("incognito.profile=performance");
        for (var config : List.of(rules, rules.withPropertyValues("incognito.spanish.enabled=false"))) {
            config.run(context -> {
                try (var scope = new Scope()) {
                    var candidate = context.getBean(Pseudonymizer.class).protect(scope, "Me llamo Luz. demo@example.org");
                    assertThat(candidate.text()).matches("Me llamo Luz[.] <EMAIL:[0-9a-f]{32}>");
                }
            });
        }
    }

    @Test
    void metersOnlyFinalSpansWithFixedTagsWhenLocalModelsAreAbsent() {
        enabled.withClassLoader(new FilteredClassLoader("incognito.onnx"))
                .withPropertyValues("incognito.metrics.enabled=true", "incognito.profile=performance",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=EMP-[0-9]{4}")
                .withBean(DetectionRule.class, () -> new DetectionRule(Detector.baseline()))
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .run(context -> {
                    var service = context.getBean(Pseudonymizer.class);
                    try (var scope = new Scope()) {
                        // The extra rule also matches the email. Its duplicate span must count only once.
                        assertThat(service.protect(scope, "EMP-1234 demo@example.org").tokens()).hasSize(2);
                        assertThat(service.protect(scope, "Keep this sentence.").tokens()).isEmpty();
                    }
                    var meters = context.getBean(MeterRegistry.class);
                    assertThat(meters.getMeters()).hasSize(4);
                    var profile = Tag.of("profile", "performance");
                    for (var outcome : List.of("matched", "empty", "error")) {
                        var timer = meters.get("incognito.detection").tag("outcome", outcome).timer();
                        assertThat(timer.getId().getTags()).containsExactlyInAnyOrder(profile, Tag.of("outcome", outcome));
                        assertThat(timer.count()).isEqualTo(outcome.equals("error") ? 0 : 1);
                    }
                    var spans = meters.get("incognito.detection.spans").counter();
                    assertThat(spans.getId().getTags()).containsExactly(profile);
                    assertThat(spans.count()).isEqualTo(2);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void observesFailuresWithoutReplacingTheDetectorException(String profile) {
        var failure = new IllegalStateException("demo@example.org");
        enabled.withPropertyValues("incognito.metrics.enabled=true", "incognito.profile=" + profile)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(Detector.class, () -> text -> {
                    throw failure;
                })
                .run(context -> {
                    var detector = context.getBean(DetectionConfiguration.ProfileDetector.class).detector();
                    assertThatThrownBy(() -> detector.detect("demo@example.org")).isSameAs(failure);
                    var meters = context.getBean(MeterRegistry.class);
                    var timer = meters.get("incognito.detection").tag("outcome", "error").timer();
                    assertThat(timer.count()).isOne();
                    assertThat(timer.getId().getTags()).containsExactlyInAnyOrder(
                            Tag.of("profile", profile), Tag.of("outcome", "error"));
                    assertThat(meters.get("incognito.detection.spans").counter().count()).isZero();
                });
    }

    @Test
    void detectionMetricsAreIndependentOfOnnxAndRequireAnAvailableRegistry() {
        var rules = enabled.withPropertyValues("incognito.profile=performance");
        rules.withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("incognito.onnx.metrics-enabled=true")
                .run(context -> assertThat(context.getBean(MeterRegistry.class).getMeters()).isEmpty());
        var measured = rules.withPropertyValues("incognito.metrics.enabled=true");
        for (var config : List.of(measured, measured.withClassLoader(new FilteredClassLoader("io.micrometer.core")))) {
            config.run(context -> {
                try (var scope = new Scope()) {
                    assertThat(context.getBean(Pseudonymizer.class).protect(scope, "demo@example.org").tokens()).hasSize(1);
                }
            });
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void usesOnlyAnUnambiguousPrimaryWhenThereAreTwoRegistries(int primaries) {
        enabled.withPropertyValues("incognito.profile=performance", "incognito.metrics.enabled=true")
                .withBean("first", MeterRegistry.class, SimpleMeterRegistry::new, bean -> bean.setPrimary(primaries >= 1))
                .withBean("second", MeterRegistry.class, SimpleMeterRegistry::new, bean -> bean.setPrimary(primaries == 2))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    try (var scope = new Scope()) {
                        assertThat(context.getBean(Pseudonymizer.class).protect(scope, "demo@example.org").tokens()).hasSize(1);
                    }
                    assertThat(context.getBean("second", MeterRegistry.class).getMeters()).isEmpty();
                    var first = context.getBean("first", MeterRegistry.class);
                    if (primaries == 1) {
                        assertThat(first.get("incognito.detection.spans").counter().count()).isEqualTo(1);
                    }
                    else {
                        assertThat(first.getMeters()).isEmpty();
                    }
                });
    }

    @Test
    void childCanDisableDetectionMetricsWhileTheParentMeasuresItsOwnProfile() {
        new ApplicationContextRunner().withUserConfiguration(DetectionConfiguration.class)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("incognito.profile=performance", "incognito.metrics.enabled=true")
                .run(parent -> {
                    var measured = parent.getBean(DetectionConfiguration.ProfileDetector.class);
                    measured.detector().detect("demo@example.org");
                    enabled.withParent(parent)
                            .withPropertyValues("incognito.profile=balanced", "incognito.metrics.enabled=false")
                            .withBean(Detector.class, () -> Detector.pattern("BADGE", Pattern.compile("EMP-1234")))
                            .run(child -> {
                                assertThat(child.getBean(DetectionConfiguration.ProfileDetector.class)).isNotSameAs(measured);
                                try (var scope = new Scope()) {
                                    var text = child.getBean(Pseudonymizer.class).protect(scope, "EMP-1234");
                                    assertThat(text.text()).matches("<BADGE:[0-9a-f]{32}>");
                                }
                            });
                    var meters = parent.getBean(MeterRegistry.class);
                    assertThat(meters.getMeters()).hasSize(4);
                    assertThat(meters.get("incognito.detection").tag("outcome", "matched").timer().count()).isOne();
                    assertThat(meters.get("incognito.detection.spans").counter().count()).isEqualTo(1);
                });
    }

    @Test
    void requiresOptInAndHonorsGlobalSwitch() {
        runner.withPropertyValues("incognito.rules[0].type=INVALID-KEY")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class)
                        .doesNotHaveBean(DetectionPolicy.class));
        enabled.withPropertyValues("incognito.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Pseudonymizer.class)
                        .doesNotHaveBean(DetectionPolicy.class));
    }

    @Test
    void applicationBeanTakesPrecedenceWithoutRequiringALocalDetector() {
        Pseudonymizer custom = (scope, text) -> scope.detectAndProtect(text, Detector.baseline());
        enabled.withBean(Pseudonymizer.class, () -> custom)
                .run(context -> {
                    assertThat(context.getBean(Pseudonymizer.class)).isSameAs(custom);
                    assertThat(context).doesNotHaveBean(DetectionPolicy.class);
                });
    }

    @Test
    void onlyRulesRunInPerformanceModeAndUnmatchedTextIsPreserved() {
        enabled.withPropertyValues("incognito.profile=performance")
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

    record TestProvider(String name, AtomicInteger opens) implements ModelProvider {
        @Override
        public Detector detector(String model) {
            assertThat(model).isEqualTo("employee-v2");
            opens.incrementAndGet();
            return Detector.pattern("EMPLOYEE", Pattern.compile("EMP-1234"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void selectsTheNamedProviderOnceWithoutOnnxAndComposesRules(String profile) {
        var selected = new AtomicInteger();
        var other = new AtomicInteger();
        enabled.withClassLoader(new FilteredClassLoader("incognito.onnx", "incognito.setup"))
                .withPropertyValues("incognito.profile=" + profile,
                        "incognito.model.provider=local", "incognito.model.name=employee-v2",
                        "incognito.rules[0].type=LOT", "incognito.rules[0].pattern=LOT-XYZ")
                .withBean("first", ModelProvider.class, () -> new TestProvider("other", other))
                .withBean("second", ModelProvider.class, () -> new TestProvider("local", selected))
                .run(context -> {
                    assertThat(context).hasNotFailed().doesNotHaveBean(Detector.class);
                    assertThat(selected).hasValue(1);
                    try (var scope = new Scope()) {
                        var service = context.getBean(Pseudonymizer.class);
                        assertThat(service.protect(scope, "EMP-1234 LOT-XYZ").text())
                                .matches("<EMPLOYEE:[0-9a-f]{32}> <LOT:[0-9a-f]{32}>");
                        assertThat(service.protect(scope, "EMP-1234").tokens()).hasSize(1);
                    }
                    assertThat(selected).hasValue(1);
                    assertThat(other).hasValue(0);
                });
    }

    @Test
    void resolvesModelPlaceholdersBeforeCallingAProvider() {
        var opens = new AtomicInteger();
        var named = enabled.withBean(ModelProvider.class, () -> new TestProvider("local", opens))
                .withPropertyValues("incognito.model.provider=${incognito.test.provider}",
                        "incognito.model.name=${incognito.test.model}");
        named.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("Could not resolve placeholder 'incognito.test.provider'"));
        var local = named.withPropertyValues("incognito.test.provider=local");
        local.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("Could not resolve placeholder 'incognito.test.model'"));
        assertThat(opens).hasValue(0);
        local.withPropertyValues("incognito.test.model=employee-v2")
                .run(context -> assertThat(context).hasNotFailed());
        assertThat(opens).hasValue(1);
    }

    @Test
    void rejectsIncompleteUnknownOrConflictingModelSettings() {
        var provider = enabled.withPropertyValues("incognito.model.provider=local");
        var named = provider.withPropertyValues("incognito.model.name=employee-v2");
        for (var incomplete : List.of(provider, enabled.withPropertyValues("incognito.model.name=employee-v2"))) {
            incomplete.run(context -> assertThat(context.getStartupFailure()).rootCause()
                    .hasMessageContaining("model.provider").hasMessageContaining("model.name"));
        }
        named.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("No ModelProvider"));
        var opens = new AtomicInteger();
        var configured = named.withBean(ModelProvider.class, () -> new TestProvider("local", opens));
        configured.withPropertyValues("incognito.rules[0].type=LOT", "incognito.rules[0].pattern=*")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("incognito.rules[0].pattern"));
        configured.withBean(Detector.class, () -> {
                    throw new AssertionError("A conflicting lazy detector should never be initialized");
                }, definition -> definition.setLazyInit(true))
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("conflicts with an incognito.Detector"));
        configured.withPropertyValues("incognito.profile=performance")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("incognito.profile=balanced or strict"));
        assertThat(opens).hasValue(0);
    }

    @Test
    void usesThePrimaryLocalDetectorAlongsideConfiguredPatternsAndSpringRules() {
        var local = Detector.pattern("CUSTOM", Pattern.compile("ABC123"));
        enabled.withPropertyValues("incognito.rules[0].type=BADGE",
                        "incognito.rules[0].pattern=EMP-[0-9]{4}")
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
        enabled.withPropertyValues("incognito.profile=" + profile, "incognito.spanish.enabled=true",
                        "incognito.rules[0].type=BADGE",
                        "incognito.rules[0].pattern=EMP-[0-9]{4}")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("incognito.profile=" + profile)
                        .hasMessageContaining("incognito.Detector"));
    }

    @Test
    void rejectsUnresolvedPatternPlaceholdersBeforeOpeningAProvider() {
        var opens = new AtomicInteger();
        var configured = enabled.withBean(ModelProvider.class, () -> new TestProvider("local", opens))
                .withPropertyValues("incognito.model.provider=local", "incognito.model.name=employee-v2",
                        "incognito.rules[0].type=LOT", "incognito.rules[0].pattern=LOT-[A-Z]{3}",
                        "incognito.rules[1].type=BADGE", "incognito.rules[1].pattern=PRIVATE-[${badge.digits}]{4}");
        configured.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("incognito.rules[1].pattern")
                .hasMessageNotContaining("PRIVATE-").hasMessageNotContaining("badge.digits"));
        assertThat(opens).hasValue(0);
        configured.withPropertyValues("badge.digits=0-9").run(context -> {
            assertThat(context).hasNotFailed();
            try (var scope = new Scope()) {
                var result = context.getBean(Pseudonymizer.class).protect(scope, "PRIVATE-1234 LOT-XYZ");
                assertThat(result.text()).matches("<BADGE:[0-9a-f]{32}> <LOT:[0-9a-f]{32}>");
            }
        });
        assertThat(opens).hasValue(1);
    }

    @Test
    void requiresRulePlaceholdersEvenInAnOtherwiseLenientApplication() {
        var rules = enabled.withInitializer(context -> context.getEnvironment()
                        .setIgnoreUnresolvableNestedPlaceholders(true))
                .withPropertyValues("incognito.profile=performance",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=PRIVATE-[${badge.digits}]{4}");
        rules.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("incognito.rules[0].pattern").hasMessageNotContaining("PRIVATE-"));
        rules.withPropertyValues("badge.digits=0-9").run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void appliesPlaceholderChecksToRulesSuppliedViaEnvironmentVariables() {
        var rules = enabled.withPropertyValues("incognito.profile=performance")
                .withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("systemEnvironment", Map.of(
                                "INCOGNITO_RULES_0_TYPE", "LOT",
                                "INCOGNITO_RULES_0_PATTERN", "PRIVATE-[${lot.range}]{3}"))));
        rules.run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("incognito.rules[0].pattern").hasMessageNotContaining("PRIVATE-"));
        rules.withPropertyValues("lot.range=A-Z").run(context -> {
            try (var scope = new Scope()) {
                assertThat(context.getBean(Pseudonymizer.class).protect(scope, "PRIVATE-XYZ").text())
                        .matches("<LOT:[0-9a-f]{32}>");
            }
        });
    }

    @Test
    void failsStartupOnIncompleteRulesInvalidTypesBadSyntaxOrEmptyMatches() {
        var rules = enabled.withPropertyValues("incognito.profile=performance",
                "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=EMP-[0-9]{4}");
        for (var pair : List.of(List.of("bad-label", "LOT"), List.of("", "LOT"), List.of("LOT", ""),
                List.of("LOT", "PRIVATE-EXPRESSION["), List.of("LOT", "a*"))) {
            rules.withPropertyValues("incognito.rules[1].type=" + pair.getFirst(),
                            "incognito.rules[1].pattern=" + pair.getLast())
                    .run(context -> assertThat(context.getStartupFailure())
                            .rootCause().hasMessageContaining("incognito.rules[1].")
                            .hasMessageNotContaining("PRIVATE-EXPRESSION"));
        }
        rules.withPropertyValues("incognito.rules[1].type=LOT")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("incognito.rules[1].pattern must be nonblank"));
    }
}

package incognito.boot;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.Scope;
import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientBuilderCustomizer;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.ai.chat.observation.ChatModelObservationDocumentation;
import org.springframework.ai.chat.observation.DefaultChatModelObservationConvention;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncognitoAdvisorAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final List<String> outbound = new ArrayList<>();
    private final ChatModel model = prompt -> {
        outbound.add(prompt.getContents());
        return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
    };
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Consumer.class)
            .withBean(ChatModel.class, () -> model);
    private final ApplicationContextRunner enabled = runner.withPropertyValues("incognito.advisor.enabled=true");

    @Test
    void advisorRequiresOptIn() {
        runner.run(context -> assertThat(context).doesNotHaveBean("incognitoChatClientBuilder"));
        enabled.withPropertyValues("incognito.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean("incognitoChatClientBuilder"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"incognito.springai", "org.springframework.ai"})
    void refusesAnExplicitGuardWhenItsDependenciesAreMissing(String excluded) {
        enabled.withClassLoader(new FilteredClassLoader(excluded))
                .withPropertyValues("incognito.profile=performance")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasMessageContaining("incognito.advisor.enabled requires incognito-spring-ai"));
    }

    @Test
    void globalDisableAlsoSuppressesTheGuardDependencyCheck() {
        enabled.withClassLoader(new FilteredClassLoader("incognito.springai"))
                .withPropertyValues("incognito.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean("incognitoChatClientBuilder"));
    }

    @Test
    void preservesTheAdvisorSettingsBeanNameAndDefaults() {
        enabled.withBean(Detector.class, Detector::baseline)
                .withBean(DispatchReview.class, () -> text -> false)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(IncognitoAdvisorAutoConfiguration.Settings.class);
                    var settings = context.getBean(IncognitoAdvisorAutoConfiguration.Settings.class);
                    assertThat(context.getBean("incognito-incognito.boot.IncognitoAdvisorAutoConfiguration$Settings"))
                            .isSameAs(settings);
                    assertThat(settings.profile()).isEqualTo(DetectionProfile.BALANCED);
                    assertThat(settings.advisor().trustedSystemPrompt()).isNull();
                });
    }

    @EnableConfigurationProperties(IncognitoAdvisorAutoConfiguration.Settings.class)
    record SettingsConsumer(IncognitoAdvisorAutoConfiguration.Settings settings) {}

    @Test
    void hostCanEnableAndInjectAdvisorSettingsAlongsideConfiguredDetectionRules() {
        enabled.withUserConfiguration(SettingsConsumer.class)
                .withPropertyValues("incognito.profile=performance",
                        "incognito.advisor.trusted-system-prompt=Write a receipt.",
                        "incognito.rules[0].type=LOT", "incognito.rules[0].pattern=LOT-[A-Z]{3}")
                .withBean(DispatchReview.class, () -> text -> text.matches("<LOT:[0-9a-f]{32}>"))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(IncognitoAdvisorAutoConfiguration.Settings.class);
                    var settings = context.getBean(SettingsConsumer.class).settings();
                    assertThat(settings.profile()).isEqualTo(DetectionProfile.PERFORMANCE);
                    assertThat(settings.advisor().trustedSystemPrompt()).isEqualTo("Write a receipt.");
                    var client = context.getBean(ChatClient.Builder.class).build();
                    client.prompt().system("Write a receipt.").user("LOT-XYZ").call().content();
                    assertThat(outbound).singleElement().asString().contains("<LOT:").doesNotContain("LOT-XYZ");
                });
    }

    @Test
    void refusesToStartWithoutLocalReview() {
        enabled.withBean(Detector.class, Detector::baseline)
                .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("DispatchReview"));
    }

    @Test
    void refusesToStartWithoutDetectorForBalancedAndStrict() {
        for (var profile : List.of("balanced", "strict")) {
            enabled.withPropertyValues("incognito.profile=" + profile)
                    .withBean(DispatchReview.class, () -> text -> false)
                    .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("incognito.Detector"));
        }
    }

    @Test
    void rejectsRuleWithoutADetector() {
        assertThatThrownBy(() -> new DetectionRule(null)).isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void additionalRulesCannotReplaceTheRequiredLocalDetector(String profile) {
        enabled.withPropertyValues("incognito.profile=" + profile)
                .withBean(DetectionRule.class, () -> new DetectionRule(Detector.baseline()))
                .withBean(DispatchReview.class, () -> text -> false)
                .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("incognito.Detector"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void addsMultipleRulesToTheConfiguredProfileAndLocalDetector(String profile) {
        var local = Detector.pattern("CUSTOM", Pattern.compile("ABC123"));
        var expected = "Me llamo <PERSON:[0-9a-f]{32}>[.] <EMAIL:[0-9a-f]{32}> <CUSTOM:[0-9a-f]{32}> "
                + "<BADGE:[0-9a-f]{32}> <LOT:[0-9a-f]{32}> "
                + (profile.equals("strict") ? "<DATE:[0-9a-f]{32}>" : "2024-06-17");
        enabled.withPropertyValues("incognito.profile=" + profile, "incognito.spanish.enabled=true")
                .withBean(Detector.class, () -> local)
                .withBean("badges", DetectionRule.class, () ->
                        new DetectionRule(Detector.pattern("BADGE", Pattern.compile("EMP-[0-9]{4}"))))
                .withBean("lots", DetectionRule.class, () ->
                        new DetectionRule(Detector.pattern("LOT", Pattern.compile("LOT-[A-Z]{3}"))))
                .withBean(DispatchReview.class, () -> text -> text.matches(expected))
                .run(context -> {
                    assertThat(context.getBean(Detector.class)).isSameAs(local);
                    var client = context.getBean(ChatClient.Builder.class).build();
                    client.prompt().user("Me llamo Luz. demo@example.org ABC123 EMP-1234 LOT-XYZ 2024-06-17").call().content();
                    assertThat(outbound).singleElement().asString().matches(expected);
                });
    }

    @Test
    void spanishCallsAndStreamsForwardOnlyReviewedTokensWithoutRestoringTheReply() {
        String input = "Me llamo Luz Niebla. DNI: 00000000Z. EMP-1234.";
        String expected = "Me llamo <PERSON:[0-9a-f]{32}>[.] DNI: <DOCUMENT:[0-9a-f]{32}>[.] <BADGE:[0-9a-f]{32}>[.]";
        var reviewed = new ArrayList<String>();
        var echo = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                outbound.add(prompt.getContents());
                return new ChatResponse(List.of(new Generation(new AssistantMessage(prompt.getContents()))));
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.defer(() -> Flux.just(call(prompt)));
            }
        };
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withPropertyValues("incognito.advisor.enabled=true", "incognito.profile=performance",
                        "incognito.spanish.enabled=true",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=EMP-[0-9]{4}")
                .withBean(ChatModel.class, () -> echo)
                .withBean(DispatchReview.class, () -> text -> {
                    if (!text.matches(expected)) {
                        return false;
                    }
                    reviewed.add(text);
                    return true;
                })
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThatThrownBy(() -> client.prompt().user(input + " Extra detail").call().content())
                            .isInstanceOfSatisfying(DispatchRejectedException.class,
                                    failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.REVIEW_DENIED));
                    assertThat(outbound).isEmpty();
                    var reply = client.prompt().user(input).call().content();
                    var streamed = client.prompt().user(input).stream().content().blockLast(Duration.ofSeconds(10));
                    assertThat(outbound).containsExactlyElementsOf(reviewed).containsExactly(reply, streamed)
                            .doesNotHaveDuplicates().allSatisfy(text -> assertThat(text).matches(expected)
                                    .doesNotContain("Luz Niebla", "00000000Z", "EMP-1234"));
                });
    }

    @Test
    void localAndGuardedProtectionAgreeWhenDniOverlapsBrazilianRg() {
        String input = "DNI: 00000000X";
        String expected = "DNI: <SENSITIVE:[0-9a-f]{32}>";
        var reviewed = new ArrayList<String>();
        enabled.withPropertyValues("incognito.pseudonymization.enabled=true",
                        "incognito.profile=performance", "incognito.spanish.enabled=true")
                .withBean(DispatchReview.class, () -> text -> {
                    reviewed.add(text);
                    return text.matches(expected);
                })
                .run(context -> {
                    try (var scope = new Scope()) {
                        var candidate = context.getBean(Pseudonymizer.class).protect(scope, input);
                        assertThat(candidate.text()).matches(expected);
                        assertThat(reviewed).isEmpty();
                        assertThat(outbound).isEmpty();
                    }
                    context.getBean(ChatClient.Builder.class).build().prompt().user(input).call().content();
                    assertThat(outbound).containsExactlyElementsOf(reviewed).singleElement().asString().matches(expected);
                });
    }

    @Test
    void guardedAndLocalProtectionShareAdditiveConfiguredRules() {
        String expected = "<SENSITIVE:[0-9a-f]{32}> <LOT:[0-9a-f]{32}>";
        String input = "team/demo@example.org LOT-XYZ";
        enabled.withPropertyValues("incognito.pseudonymization.enabled=true",
                        "incognito.profile=performance",
                        "incognito.rules[0].type=ALIAS", "incognito.rules[0].pattern=team/demo")
                .withBean(DetectionRule.class, () ->
                        new DetectionRule(Detector.pattern("LOT", Pattern.compile("LOT-[A-Z]{3}"))))
                .withBean(DispatchReview.class, () -> text -> text.matches(expected))
                .run(context -> {
                    try (var scope = new Scope()) {
                        var candidate = context.getBean(Pseudonymizer.class).protect(scope, input);
                        assertThat(candidate.text()).matches(expected);
                        assertThat(outbound).isEmpty();
                    }
                    context.getBean(ChatClient.Builder.class).build().prompt().user(input).call().content();
                    assertThat(outbound).singleElement().asString().matches(expected);
                });
    }

    @Test
    void customLocalBeanCannotReplaceGuardedDetection() {
        Pseudonymizer custom = (scope, text) -> {
            throw new AssertionError("Guard invoked the custom local bean");
        };
        enabled.withBean(Pseudonymizer.class, () -> custom)
                .withPropertyValues("incognito.pseudonymization.enabled=true",
                        "incognito.profile=performance",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=EMP-[0-9]{4}")
                .withBean(DispatchReview.class, () -> text -> text.matches("<BADGE:[0-9a-f]{32}>"))
                .run(context -> {
                    assertThat(context.getBean(Pseudonymizer.class)).isSameAs(custom);
                    context.getBean(ChatClient.Builder.class).build().prompt().user("EMP-1234").call().content();
                    assertThat(outbound).singleElement().asString().matches("<BADGE:[0-9a-f]{32}>");
                });
    }

    @Test
    void configuredRulesWorkWithoutLocalBeanAndBlockRuntimeEmptySpansBeforeReview() {
        enabled.withPropertyValues("incognito.profile=performance",
                        "incognito.rules[0].type=BADGE", "incognito.rules[0].pattern=(?=EMP)")
                .withBean(DispatchReview.class, () -> text -> {
                    throw new AssertionError("Unexpected review");
                })
                .run(context -> {
                    assertThat(context).doesNotHaveBean(Pseudonymizer.class).hasSingleBean(DetectionPolicy.class);
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThatThrownBy(() -> client.prompt().user("EMP-1234 demo@example.org").call().content())
                            .isInstanceOfSatisfying(DispatchRejectedException.class,
                                    failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.DETECTION_FAILED));
                    assertThat(outbound).isEmpty();
                });
    }

    @Test
    void performanceMergesOverlapsWithProfileRulesWithoutUsingLocalInference() {
        enabled.withPropertyValues("incognito.profile=performance")
                .withBean(Detector.class, () -> text -> {
                    throw new AssertionError("Unexpected local inference");
                })
                .withBean(DetectionRule.class, () ->
                        new DetectionRule(Detector.pattern("ALIAS", Pattern.compile("team/demo"))))
                .withBean(DispatchReview.class, () -> text -> text.matches("<SENSITIVE:[0-9a-f]{32}>"))
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    client.prompt().user("team/demo@example.org").call().content();
                    assertThat(outbound).singleElement().asString().matches("<SENSITIVE:[0-9a-f]{32}>");
                });
    }

    static class FailingRules {
        @Bean
        @Order(20)
        DetectionRule laterRule() {
            return new DetectionRule(text -> {
                throw new AssertionError("Unexpected detection after failure");
            });
        }

        @Bean
        @Order(10)
        DetectionRule failingRule() {
            return new DetectionRule(text -> {
                throw new IllegalStateException("Rule failed");
            });
        }
    }

    @Test
    void runsRulesInSpringOrderAndStopsBeforeReviewAndDispatchOnFailure() {
        enabled.withPropertyValues("incognito.profile=performance")
                .withUserConfiguration(FailingRules.class)
                .withBean(DispatchReview.class, () -> text -> {
                    throw new AssertionError("Unexpected review");
                })
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThatThrownBy(() -> client.prompt().user("demo@example.org").call().content())
                            .isInstanceOfSatisfying(DispatchRejectedException.class,
                                    failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.DETECTION_FAILED));
                    assertThat(outbound).isEmpty();
                });
    }

    @Test
    void standardBuilderUsesCustomDetectorAndLocalReview() {
        enabled.withBean(Detector.class, () -> Detector.pattern("CUSTOM", Pattern.compile("ABC123")))
                .withBean(DispatchReview.class, () -> text -> text.matches("Check <CUSTOM:[0-9a-f]{32}>"))
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThat(client.prompt().user("Check ABC123").call().content()).isEqualTo("ok");
                    assertThatThrownBy(() -> client.prompt().user("More ABC123").call().content())
                            .isInstanceOf(IllegalStateException.class);
                    assertThat(outbound).singleElement().asString().matches("Check <CUSTOM:[0-9a-f]{32}>");
                });
    }

    @Test
    void performanceUsesRulesWithoutLocalInference() {
        enabled.withPropertyValues("incognito.profile=performance")
                .withBean(DispatchReview.class, () -> text -> text.matches("<EMAIL:[0-9a-f]{32}>"))
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThat(client.prompt().user("demo@example.org").call().content()).isEqualTo("ok");
                    assertThat(outbound).singleElement().asString().matches("<EMAIL:[0-9a-f]{32}>");
                });
    }

    @Test
    void resolvesTheTrustedPromptBeforeDispatchWithoutEchoingIt() {
        var active = enabled.withPropertyValues("incognito.profile=performance")
                .withBean(DispatchReview.class, () -> text -> text.matches("<EMAIL:[0-9a-f]{32}>"));
        String setting = "incognito.advisor.trusted-system-prompt=";
        String unresolved = setting + "PRIVATE ${incognito.test.unset}";
        active.withPropertyValues(unresolved).run(context -> assertThat(context.getStartupFailure()).rootCause()
                .hasMessageContaining("incognito.advisor.trusted-system-prompt")
                .hasMessageNotContaining("PRIVATE").hasMessageNotContaining("incognito.test.unset"));
        runner.withPropertyValues(unresolved, "incognito.pseudonymization.enabled=true", "incognito.profile=performance")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean("incognitoChatClientBuilder"));
        active.withPropertyValues(setting + "${incognito.test.unset:Write a receipt.}").run(context -> {
            var client = context.getBean(ChatClient.Builder.class).build();
            assertThat(client.prompt().system("Write a receipt.").user("demo@example.org").call().content()).isEqualTo("ok");
            assertThat(outbound).singleElement().asString().startsWith("Write a receipt.").doesNotContain("demo@example.org");
        });
    }

    @Test
    void enforcesTheConfiguredSystemLiteralBeforeDispatch() {
        enabled.withPropertyValues("incognito.profile=performance",
                        "incognito.advisor.trusted-system-prompt=Write a receipt.")
                .withBean(DispatchReview.class, () -> text -> text.matches("<EMAIL:[0-9a-f]{32}>"))
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    var email = "demo@example.org";
                    assertThatThrownBy(() -> client.prompt().user(email).call().content())
                            .isInstanceOf(IllegalStateException.class);
                    assertThatThrownBy(() -> client.prompt().system("Write a receipt. Extra")
                            .user(email).call().content()).isInstanceOf(IllegalStateException.class);
                    assertThat(client.prompt().system("Write a receipt.").user(email).call().content()).isEqualTo("ok");
                    assertThat(outbound).singleElement().asString().startsWith("Write a receipt.").doesNotContain(email);
                });
    }

    @Test
    void rejectsCompetingBuildersEvenWhenPrimary() {
        for (boolean primary : List.of(false, true)) {
            enabled.withBean(Detector.class, Detector::baseline)
                    .withBean(DispatchReview.class, () -> text -> false)
                    .withBean("otherBuilder", ChatClient.Builder.class, () -> ChatClient.builder(model),
                            definition -> definition.setPrimary(primary))
                    .run(context -> assertThat(context.getStartupFailure())
                            .hasMessageContaining("exclusive ownership of ChatClient.Builder"));
        }
    }

    @Test
    void requiresAModelBeforeAnyConsumerIsCreated() {
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withPropertyValues("incognito.advisor.enabled=true", "incognito.profile=performance")
                .withBean(DispatchReview.class, () -> text -> false)
                .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("ChatModel"));
    }

    @Test
    void createsIndependentBuildersWithoutRawInputObserversOrCustomizers() {
        var observations = new AtomicInteger();
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }

            @Override
            public void onStart(Observation.Context context) {
                observations.incrementAndGet();
            }
        });
        enabled.withPropertyValues("incognito.profile=performance")
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(ChatClientBuilderCustomizer.class, () -> builder -> {
                    throw new AssertionError("Unsafe customizer invoked");
                })
                .withBean(DispatchReview.class, () -> text -> text.matches("<EMAIL:[0-9a-f]{32}>"))
                .run(context -> {
                    assertThat(context).hasSingleBean(ChatClient.Builder.class).doesNotHaveBean(IncognitoAdvisor.class);
                    var first = context.getBean(ChatClient.Builder.class).defaultSystem("Unexpected.");
                    var second = context.getBean(ChatClient.Builder.class);
                    assertThat(first).isNotSameAs(second);
                    assertThat(second.build().prompt().user("demo@example.org").call().content()).isEqualTo("ok");
                    assertThat(observations).hasValue(0);
                    assertThat(outbound).singleElement().asString().matches("<EMAIL:[0-9a-f]{32}>");
                });
    }

    @Test
    void modelObservationsSeeOnlyApprovedTokenizedPrompts() {
        var registry = ObservationRegistry.create();
        var observations = new ArrayList<Observation.Context>();
        var approved = new ArrayList<String>();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }

            @Override
            public void onStart(Observation.Context context) {
                observations.add(context);
            }
        });
        var instrumentedModel = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                var observationContext = ChatModelObservationContext.builder().prompt(prompt).provider("test").build();
                return ChatModelObservationDocumentation.CHAT_MODEL_OPERATION
                        .observation(null, new DefaultChatModelObservationConvention(), () -> observationContext, registry)
                        .observe(() -> model.call(prompt));
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.defer(() -> Flux.just(call(prompt)));
            }
        };
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withPropertyValues("incognito.advisor.enabled=true", "incognito.profile=performance",
                        "incognito.metrics.enabled=true")
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(ChatModel.class, () -> instrumentedModel)
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(DispatchReview.class, () -> text -> {
                    if (text.matches("Check <EMAIL:[0-9a-f]{32}>")) {
                        assertThat(observations).hasSize(approved.size());
                        approved.add(text);
                        return true;
                    }
                    return false;
                })
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThat(client.prompt().user("Check demo@example.org").call().content()).isEqualTo("ok");
                    assertThat(client.prompt().user("Check demo@example.org").stream().content()
                            .blockLast(Duration.ofSeconds(10))).isEqualTo("ok");
                    assertThatThrownBy(() -> client.prompt().user("More demo@example.org").call().content())
                            .isInstanceOfSatisfying(DispatchRejectedException.class,
                                    failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.REVIEW_DENIED));
                    assertThatThrownBy(() -> client.prompt().user("More demo@example.org").stream().content()
                            .blockLast(Duration.ofSeconds(10))).isInstanceOfSatisfying(DispatchRejectedException.class,
                                    failure -> assertThat(failure.reason()).isEqualTo(DispatchRejectedException.Reason.REVIEW_DENIED));
                    // Both calls and both streams run detection, even when the subsequent review denies dispatch.
                    var meters = context.getBean(MeterRegistry.class);
                    assertThat(meters.get("incognito.detection").tag("outcome", "matched").timer().count()).isEqualTo(4);
                    assertThat(meters.get("incognito.detection.spans").counter().count()).isEqualTo(4);
                    assertThat(approved).hasSize(2);
                    assertThat(observations).allSatisfy(observation ->
                            assertThat(observation).isInstanceOf(ChatModelObservationContext.class))
                            .extracting(observation -> ((ChatModelObservationContext) observation).getRequest().getContents())
                            .containsExactlyElementsOf(approved);
                    assertThat(outbound).containsExactlyElementsOf(approved);
                });
    }
}

package incognito.boot;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

import incognito.Detector;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientCustomizer;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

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
    private final ApplicationContextRunner enabled = runner.withPropertyValues("spring.incognito.advisor.enabled=true");

    @Test
    void advisorRequiresOptIn() {
        runner.run(context -> assertThat(context).doesNotHaveBean("incognitoChatClientBuilder"));
        enabled.withPropertyValues("spring.incognito.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean("incognitoChatClientBuilder"));
    }

    @Test
    void refusesToStartWithoutLocalReview() {
        enabled.withBean(Detector.class, Detector::baseline)
                .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("DispatchReview"));
    }

    @Test
    void refusesToStartWithoutDetectorForBalancedAndStrict() {
        for (var profile : List.of("balanced", "strict")) {
            enabled.withPropertyValues("spring.incognito.profile=" + profile)
                    .withBean(DispatchReview.class, () -> text -> false)
                    .run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("incognito.Detector"));
        }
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
        enabled.withPropertyValues("spring.incognito.profile=performance")
                .withBean(DispatchReview.class, () -> text -> text.matches("<EMAIL:[0-9a-f]{32}>"))
                .run(context -> {
                    var client = context.getBean(ChatClient.Builder.class).build();
                    assertThat(client.prompt().user("demo@example.org").call().content()).isEqualTo("ok");
                    assertThat(outbound).singleElement().asString().matches("<EMAIL:[0-9a-f]{32}>");
                });
    }

    @Test
    void enforcesTheConfiguredSystemLiteralBeforeDispatch() {
        enabled.withPropertyValues("spring.incognito.profile=performance",
                        "spring.incognito.advisor.trusted-system-prompt=Write a receipt.")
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
                .withPropertyValues("spring.incognito.advisor.enabled=true", "spring.incognito.profile=performance")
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
        enabled.withPropertyValues("spring.incognito.profile=performance")
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(ChatClientCustomizer.class, () -> builder -> {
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
}

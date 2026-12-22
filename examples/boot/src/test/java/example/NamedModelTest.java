package example;

import java.time.Duration;
import java.util.regex.Pattern;

import example.ClinicConsumerTest.LocalModel;
import incognito.Detector;
import incognito.ModelProvider;
import incognito.Scope;
import incognito.boot.DetectionPolicy;
import incognito.boot.Pseudonymizer;
import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import incognito.springai.ProtectedChat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnableAutoConfiguration
class NamedModelTest {
    private static final String APPROVED = "Bluebird, DNI: 00000000Z";
    private static final String CONFLICT = "Bluebird, DNI: 00000000X";
    private static final String TEMPLATE = "<PROJECT:[0-9a-f]{32}>, DNI: <DOCUMENT:[0-9a-f]{32}>";

    static class CompanyModels implements ModelProvider {
        int opens;

        @Override
        public String name() {
            return "company";
        }

        @Override
        public Detector detector(String model) {
            if (!"projects-v2".equals(model)) {
                throw new IllegalArgumentException("Unknown company model");
            }
            opens++;
            // A deterministic stand-in for the company's local detector.
            return Detector.pattern("PROJECT", Pattern.compile("\\bBluebird\\b"));
        }
    }

    @Bean
    CompanyModels companyModels() {
        return new CompanyModels();
    }

    @Bean
    LocalModel chatModel() {
        return new LocalModel();
    }

    @Bean
    DispatchReview dispatchReview() {
        return text -> text.matches(TEMPLATE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strict"})
    void sharesOneNamedDetectorAcrossLocalProtectionCallsAndStreams(String profile) {
        try (var app = SpringApplication.run(NamedModelTest.class,
                "--incognito.pseudonymization.enabled=true", "--incognito.advisor.enabled=true",
                "--incognito.profile=" + profile, "--incognito.spanish.enabled=true",
                "--incognito.model.provider=company", "--incognito.model.name=projects-v2")) {
            var provider = app.getBean(CompanyModels.class);
            assertEquals(1, provider.opens);
            assertTrue(app.getBeansOfType(Detector.class).isEmpty());
            var local = app.getBean(Pseudonymizer.class);
            try (var scope = new Scope()) {
                assertTrue(local.protect(scope, APPROVED).text().matches(TEMPLATE));
                // This DNI also matches the Brazilian RG rule.
                assertTrue(local.protect(scope, CONFLICT).text()
                        .matches("<PROJECT:[0-9a-f]{32}>, DNI: <SENSITIVE:[0-9a-f]{32}>"));
            }

            var client = app.getBean(ChatClient.Builder.class).build();
            var model = app.getBean(LocalModel.class);
            var failure = assertThrows(DispatchRejectedException.class,
                    () -> client.prompt().user(CONFLICT).call().content());
            assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, failure.reason());
            var streamFailure = assertThrows(DispatchRejectedException.class,
                    () -> client.prompt().user(CONFLICT).stream().content().blockLast(Duration.ofSeconds(10)));
            assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, streamFailure.reason());
            assertTrue(model.received.isEmpty());

            assertEquals("OK", client.prompt().user(APPROVED).call().content());
            assertEquals("OK", client.prompt().user(APPROVED).stream().content().blockLast(Duration.ofSeconds(10)));
            var chat = app.getBean(ProtectedChat.class);
            var detector = app.getBean(DetectionPolicy.class).detector();
            var review = app.getBean(DispatchReview.class);
            try (var scope = new Scope()) {
                chat.callReviewed(scope, APPROVED, detector, review::approve);
                chat.streamReviewed(scope, APPROVED, detector, review::approve).blockLast(Duration.ofSeconds(10));
            }
            assertEquals(4, model.received.size());
            for (var messages : model.received) {
                assertEquals(1, messages.size());
                assertTrue(messages.getFirst().matches(TEMPLATE));
            }
            assertEquals(1, provider.opens);
        }
    }
}

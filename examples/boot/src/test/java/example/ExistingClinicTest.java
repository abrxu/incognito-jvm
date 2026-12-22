package example;

import java.time.Duration;
import java.util.List;

import example.ClinicConsumerTest.LocalModel;
import incognito.springai.DispatchRejectedException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientBuilderCustomizer;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.Banner;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExistingClinicTest {

    private static final String SYSTEM = "Confirm the appointment.";
    private static final String REQUEST = "Send to demo@example.org.";
    private static final String PROTECTED_REQUEST = "Send to <EMAIL:[0-9a-f]{32}>[.]";

    static class ExistingClient {

        @Bean
        ChatClient clinicClient(ChatClient.Builder builder) {
            return builder.build();
        }

        @Bean
        ChatClientBuilderCustomizer appointmentInstruction() {
            return builder -> builder.defaultSystem(SYSTEM);
        }
    }

    static class MigratedClient {

        @Bean
        ChatClient clinicClient(ChatClient.Builder builder) {
            return builder.defaultSystem(SYSTEM).build();
        }
    }

    static class ManualClient {

        @Bean
        ChatClient clinicClient(ChatModel model) {
            return ChatClient.create(model);
        }
    }

    static class ExistingBuilder {

        @Bean
        ChatClient.Builder clinicBuilder(ChatModel model) {
            return ChatClient.builder(model);
        }
    }

    @Test
    void enablingTheAdvisorProtectsTheInjectedBuilderAndSkipsTheCustomizer() {
        try (var app = start(ExistingClient.class, "--incognito.advisor.enabled=false")) {
            app.getBean(ChatClient.class).prompt().user(REQUEST).call().content();
            assertEquals(List.of(List.of(SYSTEM, REQUEST)), app.getBean(LocalModel.class).received);
        }
        try (var app = start(ExistingClient.class)) {
            app.getBean(ChatClient.class).prompt().user(REQUEST).call().content();
            var received = app.getBean(LocalModel.class).received;
            assertEquals(1, received.size());
            assertEquals(1, received.getFirst().size());
            assertTrue(received.getFirst().getFirst().matches(PROTECTED_REQUEST));
        }
    }

    @Test
    void malformedSwitchesStopStartupEvenWithLazyClients() {
        for (var key : List.of("incognito.enabled", "incognito.advisor.enabled")) {
            var failure = assertThrows(IllegalStateException.class,
                    () -> start(ExistingClient.class, "--" + key + "=treu",
                            "--spring.main.lazy-initialization=true", "--logging.level.root=OFF").close());
            assertEquals(key + " must be true or false", failure.getMessage());
        }
    }

    @Test
    void explicitGlobalDisableIgnoresTheAdvisorSettingAndKeepsTheOrdinaryBuilder() {
        try (var app = start(ExistingClient.class, "--incognito.enabled=false",
                "--incognito.advisor.enabled=treu")) {
            app.getBean(ChatClient.class).prompt().user(REQUEST).call().content();
            assertEquals(List.of(List.of(SYSTEM, REQUEST)), app.getBean(LocalModel.class).received);
        }
    }

    @Test
    void theTrustedInstructionMustBeSuppliedExplicitly() {
        try (var app = start(ExistingClient.class, "--incognito.advisor.trusted-system-prompt=" + SYSTEM)) {
            var client = app.getBean(ChatClient.class);
            var model = app.getBean(LocalModel.class);
            var call = assertThrows(IllegalStateException.class, () -> client.prompt().user(REQUEST).call().content());
            var stream = assertThrows(IllegalStateException.class, () -> client.prompt().user(REQUEST)
                    .stream().content().blockLast(Duration.ofSeconds(10)));
            assertEquals("Supply the exact trusted system message with defaultSystem(...) or system(...)",
                    call.getMessage());
            assertEquals(call.getMessage(), stream.getMessage());
            assertTrue(model.received.isEmpty());
            client.prompt().system(SYSTEM).user(REQUEST).call().content();
            assertProtectedAppointment(model);
        }
    }

    @Test
    void theMigratedClientRejectsUnexpectedTextAndStreamsWithItsDefaultInstruction() {
        try (var app = start(MigratedClient.class, "--incognito.advisor.trusted-system-prompt=" + SYSTEM)) {
            var client = app.getBean(ChatClient.class);
            var model = app.getBean(LocalModel.class);
            var timeout = Duration.ofSeconds(10);
            var blocked = client.prompt().user(REQUEST + " Extra detail").stream().content();
            var failure = assertThrows(DispatchRejectedException.class, () -> blocked.blockLast(timeout));
            assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, failure.reason());
            assertTrue(model.received.isEmpty());
            var approved = client.prompt().user(REQUEST).stream().content();
            assertTrue(model.received.isEmpty());
            assertEquals("OK", approved.blockLast(timeout));
            assertProtectedAppointment(model);
        }
    }

    private static void assertProtectedAppointment(LocalModel model) {
        assertEquals(1, model.received.size());
        var messages = model.received.getFirst();
        assertEquals(2, messages.size());
        assertEquals(SYSTEM, messages.getFirst());
        assertTrue(messages.getLast().matches(PROTECTED_REQUEST));
    }

    @Test
    void manuallyCreatedClientsAndDirectModelCallsRemainOutsideTheGuard() {
        try (var app = start(ManualClient.class)) {
            var model = app.getBean(LocalModel.class);
            var client = app.getBean(ChatClient.class);
            var timeout = Duration.ofSeconds(10);
            var original = List.of(REQUEST);
            assertEquals("OK", client.prompt().user(REQUEST).call().content());
            var manualStream = client.prompt().user(REQUEST).stream().content();
            assertEquals(List.of(original), model.received);
            assertEquals("OK", manualStream.blockLast(timeout));
            assertEquals(List.of(original, original), model.received);

            model.received.clear();
            model.call(new Prompt(REQUEST));
            var directStream = model.stream(new Prompt(REQUEST));
            assertEquals(List.of(original), model.received);
            directStream.blockLast(timeout);
            assertEquals(List.of(original, original), model.received);
        }
    }

    @Test
    void aCompetingBuilderStopsStartup() {
        var failure = assertThrows(IllegalStateException.class,
                () -> start(ExistingBuilder.class, "--logging.level.root=OFF").close());
        assertTrue(failure.getMessage().contains("exclusive ownership of ChatClient.Builder"));
    }

    private static ConfigurableApplicationContext start(Class<?> config, String... args) {
        return new SpringApplicationBuilder(ClinicConsumerTest.class, config)
                .bannerMode(Banner.Mode.OFF).logStartupInfo(false).run(args);
    }
}

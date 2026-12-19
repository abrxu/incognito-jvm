package incognito.boot;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import incognito.Conversation;
import incognito.ConversationStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationStoreAutoConfigurationTests {

    @EnableAutoConfiguration
    static class Consumer {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Consumer.class);
    private final ApplicationContextRunner enabled = runner.withPropertyValues("incognito.conversation.enabled=true");

    @Test
    void requiresExplicitOptInAndHonorsGlobalSwitch() {
        runner.run(context -> assertThat(context).doesNotHaveBean(ConversationStore.class));
        enabled.withPropertyValues("incognito.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ConversationStore.class));
    }

    @Test
    void supportsBoundedLocalStorageWithoutAModelAndClosesHandlesOnShutdown() {
        var handle = new AtomicReference<Conversation>();
        enabled.withPropertyValues("incognito.conversation.max-conversations=1",
                        "incognito.conversation.ttl=15m", "incognito.conversation.max-turns=3",
                        "incognito.conversation.max-references=9")
                .run(context -> {
                    assertThat(context).hasSingleBean(ConversationStore.class);
                    var store = context.getBean(ConversationStore.class);
                    handle.set(store.get("alice", "one"));
                    assertThatThrownBy(() -> store.get("bob", "two")).hasMessage("Conversation capacity reached");
                    var settings = context.getBean(ConversationStoreAutoConfiguration.Settings.class);
                    assertThat(settings.ttl()).isEqualTo(Duration.ofMinutes(15));
                    assertThat(settings.maxTurns()).isEqualTo(3);
                    assertThat(settings.maxReferences()).isEqualTo(9);
                });
        assertThat(handle.get().isClosed()).isTrue();
    }

    @Test
    void rejectsNonPositiveLifetimeOnStartup() {
        enabled.withPropertyValues("incognito.conversation.ttl=0s")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Conversation TTL and limits must be positive"));
    }

    @Test
    void honorsUserStoreWithoutBindingUnusedSettings() {
        try (var custom = new ConversationStore(Duration.ofSeconds(10), 2, 2, 20)) {
            enabled.withBean(ConversationStore.class, () -> custom)
                    .withPropertyValues("incognito.conversation.ttl=invalid")
                    .run(context -> assertThat(context.getBean(ConversationStore.class)).isSameAs(custom));
        }
    }
}

package incognito.boot;

import incognito.Scope;
import incognito.springai.ProtectedChat;
import incognito.springai.ProtectedTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class IncognitoAutoConfigurationTests {

    private final ChatModel model = prompt -> {
        throw new AssertionError("Starting a context must never call the provider");
    };

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(IncognitoAutoConfiguration.class));

    @EnableAutoConfiguration
    static class Consumer {}

    @Test
    void discoversAdapterFromImportsWithoutExplicitConfiguration() {
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withBean(ChatModel.class, () -> model)
                .run(context -> assertThat(context).hasSingleBean(ProtectedChat.class).hasSingleBean(ProtectedTools.class));
    }

    @Test
    void backsOffWhenDisabled() {
        runner.withBean(ChatModel.class, () -> model).withPropertyValues("spring.incognito.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ProtectedChat.class).doesNotHaveBean(ProtectedTools.class));
    }

    @Test
    void backsOffWithoutAModel() {
        runner.run(context -> assertThat(context).doesNotHaveBean(ProtectedChat.class).doesNotHaveBean(ProtectedTools.class));
    }

    @Test
    void backsOffWithoutSpringAi() {
        runner.withClassLoader(new FilteredClassLoader("org.springframework.ai"))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ProtectedChat.class).doesNotHaveBean(ProtectedTools.class));
    }

    @Test
    void localProtectionWorksWithAHostChatModelAndNoIncognitoAdapter() {
        new ApplicationContextRunner().withUserConfiguration(Consumer.class)
                .withClassLoader(new FilteredClassLoader("incognito.springai"))
                .withBean(ChatModel.class, () -> model)
                .withPropertyValues("spring.incognito.pseudonymization.enabled=true", "spring.incognito.profile=performance")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(Pseudonymizer.class)
                            .doesNotHaveBean("protectedChat").doesNotHaveBean("protectedTools")
                            .doesNotHaveBean("incognitoChatClientBuilder");
                    assertThat(context.getBean(ChatModel.class)).isSameAs(model);
                    try (var scope = new Scope()) {
                        var result = context.getBean(Pseudonymizer.class).protect(scope, "demo@example.org");
                        assertThat(result.text()).matches("<EMAIL:[0-9a-f]{32}>");
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(classes = {ProtectedChat.class, ProtectedTools.class})
    void backsOffIfEitherAdapterClassIsMissing(Class<?> missing) {
        runner.withClassLoader(new FilteredClassLoader(missing))
                .withBean(ChatModel.class, () -> model)
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean("protectedChat").doesNotHaveBean("protectedTools"));
    }

    @Test
    void leavesAmbiguousModelsToTheHost() {
        runner.withBean("alpha", ChatModel.class, () -> model)
                .withBean("beta", ChatModel.class, () -> model)
                .run(context -> assertThat(context).doesNotHaveBean(ProtectedChat.class).doesNotHaveBean(ProtectedTools.class));
    }

    @Test
    void acceptsAnExplicitPrimaryModel() {
        runner.withBean("alpha", ChatModel.class, () -> model, definition -> definition.setPrimary(true))
                .withBean("beta", ChatModel.class, () -> model)
                .run(context -> assertThat(context).hasSingleBean(ProtectedChat.class).hasSingleBean(ProtectedTools.class));
    }

    @Test
    void preservesUserBean() {
        var custom = new ProtectedChat(model);
        runner.withBean(ChatModel.class, () -> model).withBean("custom", ProtectedChat.class, () -> custom)
                .run(context -> assertThat(context.getBean(ProtectedChat.class)).isSameAs(custom));
    }
}

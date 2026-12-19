package incognito.boot;

import incognito.springai.ProtectedChat;
import incognito.springai.ProtectedTools;
import org.junit.jupiter.api.Test;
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

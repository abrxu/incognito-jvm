package incognito.boot;

import incognito.DetectionProfile;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import incognito.springai.ProtectedChat;
import incognito.springai.ProtectedTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;

@AutoConfiguration(beforeName = "org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration",
        after = OnnxAutoConfiguration.class)
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "spring.incognito.advisor", name = "enabled", havingValue = "true")
public class IncognitoAdvisorAutoConfiguration {

    private static final String BUILDER_NAME = "incognitoChatClientBuilder";
    private static final String OWNERSHIP_ERROR = "Spring Incognito requires exclusive ownership of ChatClient.Builder";

    public record Settings(DetectionProfile profile, Advisor advisor) {}

    @ConfigurationProperties("spring.incognito.advisor")
    public record Advisor(String trustedSystemPrompt) {}

    static final class GuardedBuilderFactory {

        private final ChatClient.Builder template;

        private GuardedBuilderFactory(ChatClient.Builder template) {
            this.template = template;
        }

        private ChatClient.Builder create() {
            return template.clone();
        }
    }

    @Bean
    static BeanFactoryPostProcessor requireExclusiveIncognitoBuilder() {
        return factory -> {
            // An explicit opt-in must never fall back to the ordinary Spring AI builder.
            if (!factory.containsBeanDefinition(BUILDER_NAME)) {
                throw new IllegalStateException("spring.incognito.advisor.enabled requires incognito-spring-ai "
                        + "and the Spring AI chat client");
            }
            if (!(factory.getBeanDefinition(BUILDER_NAME) instanceof AnnotatedBeanDefinition definition)
                    || !Guard.class.getName().equals(definition.getMetadata().getClassName())) {
                throw new IllegalStateException(OWNERSHIP_ERROR);
            }
            var names = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(factory, ChatClient.Builder.class, true, false);
            if (names.length != 1 || !BUILDER_NAME.equals(names[0])) {
                throw new IllegalStateException(OWNERSHIP_ERROR);
            }
        };
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({ChatClient.class, ChatModel.class, IncognitoAdvisor.class, DispatchReview.class,
            ProtectedChat.class, ProtectedTools.class})
    @Import(DetectionConfiguration.class)
    @EnableConfigurationProperties(Advisor.class)
    static class Guard {

        @Bean
        Settings incognitoAdvisorSettings(DetectionConfiguration.Settings settings, Advisor advisor) {
            return new Settings(settings.profile(), advisor);
        }

        @Bean
        @Lazy(false)
        GuardedBuilderFactory incognitoBuilderFactory(Settings settings, DetectionConfiguration.ProfileDetector profile,
                DispatchReview review, ChatModel model) {
            var template = IncognitoAdvisor.builder(model, profile.detector(), review, settings.advisor().trustedSystemPrompt());
            return new GuardedBuilderFactory(template);
        }

        @Bean(BUILDER_NAME)
        @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
        ChatClient.Builder incognitoChatClientBuilder(GuardedBuilderFactory factory) {
            return factory.create();
        }
    }
}

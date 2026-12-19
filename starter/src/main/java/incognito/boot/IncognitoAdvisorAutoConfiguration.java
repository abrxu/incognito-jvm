package incognito.boot;

import java.util.stream.Stream;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;

@AutoConfiguration(before = ChatClientAutoConfiguration.class, after = OnnxAutoConfiguration.class)
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "spring.incognito.advisor", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(IncognitoAdvisorAutoConfiguration.Settings.class)
public class IncognitoAdvisorAutoConfiguration {

    private static final String BUILDER_NAME = "incognitoChatClientBuilder";

    @ConfigurationProperties("spring.incognito")
    public record Settings(@DefaultValue("BALANCED") DetectionProfile profile, @DefaultValue Advisor advisor) {}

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
            var names = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(factory, ChatClient.Builder.class, true, false);
            if (names.length != 1 || !BUILDER_NAME.equals(names[0])
                    || !factory.containsBeanDefinition(BUILDER_NAME)
                    || !(factory.getBeanDefinition(BUILDER_NAME) instanceof AnnotatedBeanDefinition definition)
                    || !IncognitoAdvisorAutoConfiguration.class.getName().equals(definition.getMetadata().getClassName())) {
                throw new IllegalStateException("Spring Incognito requires exclusive ownership of ChatClient.Builder");
            }
        };
    }

    @Bean
    @Lazy(false)
    GuardedBuilderFactory incognitoBuilderFactory(Settings settings, ObjectProvider<Detector> detectors,
            ObjectProvider<DetectionRule> rules, DispatchReview review, ChatModel model) {
        var profile = settings.profile();
        var local = profile == DetectionProfile.PERFORMANCE ? null : detectors.getObject();
        var sources = Stream.concat(Stream.of(profile.detector(local)), rules.orderedStream().map(DetectionRule::detector))
                .toArray(Detector[]::new);
        var detector = sources.length == 1 ? sources[0] : Detector.combine(sources);
        var template = IncognitoAdvisor.builder(model, detector, review, settings.advisor().trustedSystemPrompt());
        return new GuardedBuilderFactory(template);
    }

    @Bean(BUILDER_NAME)
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    ChatClient.Builder incognitoChatClientBuilder(GuardedBuilderFactory factory) {
        return factory.create();
    }
}

package incognito.boot;

import java.time.Duration;

import incognito.ConversationStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "spring.incognito.conversation", name = "enabled", havingValue = "true")
@ConditionalOnMissingBean(ConversationStore.class)
@EnableConfigurationProperties(ConversationStoreAutoConfiguration.Settings.class)
public class ConversationStoreAutoConfiguration {

    @ConfigurationProperties("spring.incognito.conversation")
    public record Settings(@DefaultValue("30m") Duration ttl, @DefaultValue("256") int maxConversations,
            @DefaultValue("32") int maxTurns, @DefaultValue("1024") int maxReferences) {}

    @Bean(destroyMethod = "close")
    ConversationStore conversationStore(Settings settings) {
        return new ConversationStore(settings.ttl(), settings.maxConversations(), settings.maxTurns(),
                settings.maxReferences());
    }
}

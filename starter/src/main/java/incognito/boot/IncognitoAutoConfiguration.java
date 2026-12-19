package incognito.boot;

import incognito.springai.ProtectedChat;
import incognito.springai.ProtectedTools;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

@AutoConfiguration
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnClass({ChatModel.class, ProtectedChat.class, ProtectedTools.class})
@ConditionalOnSingleCandidate(ChatModel.class)
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
public class IncognitoAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ProtectedChat protectedChat(ChatModel model) {
        return new ProtectedChat(model);
    }

    @Bean
    @ConditionalOnMissingBean
    ProtectedTools protectedTools(ChatModel model) {
        return new ProtectedTools(model);
    }
}

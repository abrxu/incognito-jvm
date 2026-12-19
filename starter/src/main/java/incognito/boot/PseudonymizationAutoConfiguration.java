package incognito.boot;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Lazy;

@AutoConfiguration(after = OnnxAutoConfiguration.class)
@ConditionalOnProperty(prefix = "spring.incognito", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "spring.incognito.pseudonymization", name = "enabled", havingValue = "true")
@ConditionalOnMissingBean(Pseudonymizer.class)
@Import(DetectionConfiguration.class)
public class PseudonymizationAutoConfiguration {

    @Bean
    @Lazy(false)
    Pseudonymizer pseudonymizer(DetectionConfiguration.ProfileDetector profile) {
        return (scope, text) -> scope.detectAndProtect(text, profile.detector());
    }
}

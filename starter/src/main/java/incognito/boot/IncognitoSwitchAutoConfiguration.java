package incognito.boot;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.ConfigurationPropertyState;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

@AutoConfiguration
class IncognitoSwitchAutoConfiguration {

    private static final ConfigurationPropertyName OLD_PREFIX = ConfigurationPropertyName.of("spring.incognito");
    private static final ConfigurationPropertyName OLD_ADVISOR_SWITCH = OLD_PREFIX.append("advisor").append("enabled");

    // A typo skips a matching @ConditionalOnProperty and can leave the ordinary
    // Spring AI builder active. Check the same literals before creating clients.
    @Bean
    static BeanFactoryPostProcessor validateIncognitoSwitches(Environment environment) {
        return factory -> {
            // Some sources can resolve an advisor opt-in without listing the corresponding key.
            for (var source : ConfigurationPropertySources.get(environment)) {
                if (source.containsDescendantOf(OLD_PREFIX) == ConfigurationPropertyState.PRESENT
                        || source.getConfigurationProperty(OLD_ADVISOR_SWITCH) != null) {
                    throw new IllegalStateException("Replace spring.incognito.* with incognito.*");
                }
            }
            if (!enabled(environment, "enabled", true)) {
                return;
            }
            enabled(environment, "advisor.enabled", false);
            enabled(environment, "pseudonymization.enabled", false);
            enabled(environment, "spanish.enabled", false);
            enabled(environment, "conversation.enabled", false);
            enabled(environment, "metrics.enabled", false);
            if (enabled(environment, "onnx.enabled", false)) {
                enabled(environment, "onnx.metrics-enabled", false);
            }
        };
    }

    private static boolean enabled(Environment environment, String suffix, boolean defaultValue) {
        var key = "incognito." + suffix;
        // Check presence without resolving or echoing the misspelled property's value.
        var typo = key.replace("enabled", "enable");
        if (environment.containsProperty(typo)) {
            throw new IllegalStateException("Replace " + typo + " with " + key);
        }
        var value = environment.getProperty(key, Boolean.toString(defaultValue));
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new IllegalStateException(key + " must be true or false");
        }
        return Boolean.parseBoolean(value);
    }
}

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
            if (!enabled(environment, "incognito", true)) {
                return;
            }
            enabled(environment, "incognito.advisor", false);
            enabled(environment, "incognito.pseudonymization", false);
            enabled(environment, "incognito.spanish", false);
            enabled(environment, "incognito.conversation", false);
            enabled(environment, "incognito.metrics", false);
            if (enabled(environment, "incognito.onnx", false)) {
                booleanProperty(environment, "incognito.onnx.metrics-enabled", false);
            }
        };
    }

    private static boolean enabled(Environment environment, String prefix, boolean defaultValue) {
        var typo = prefix + ".enable";
        var key = prefix + ".enabled";
        // Check presence without resolving or echoing a misspelled property's value.
        if (environment.containsProperty(typo)) {
            throw new IllegalStateException("Replace " + typo + " with " + key);
        }
        return booleanProperty(environment, key, defaultValue);
    }

    private static boolean booleanProperty(Environment environment, String key, boolean defaultValue) {
        var value = environment.getProperty(key, Boolean.toString(defaultValue));
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new IllegalStateException(key + " must be true or false");
        }
        return Boolean.parseBoolean(value);
    }
}

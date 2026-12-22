package incognito.quarkus;

import java.util.Map;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SwitchNameTests {

    @ParameterizedTest
    @CsvSource({
            "QUARKUS_INCOGNITO_SPANISH_ENABLE, quarkus.incognito.spanish.enabled",
            "QUARKUS_INCOGNITO_METRICS_ENABLE, quarkus.incognito.metrics.enabled",
            "QUARKUS_INCOGNITO_ONNX_ENABLE, quarkus.incognito.onnx.enabled",
            "QUARKUS_INCOGNITO_ONNX_METRICS_ENABLE, quarkus.incognito.onnx.metrics-enabled"
    })
    void suggestsThePropertyWithoutEchoingTheEnvironmentValue(String variable, String corrected) {
        var properties = new SmallRyeConfigBuilder()
                .withSources(new EnvConfigSource(Map.of(variable, "private-value"), 300))
                .build();

        assertThatThrownBy(() -> IncognitoProducer.validateSwitchNames(properties))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Use " + corrected)
                .hasMessageNotContaining("private-value");
    }

    @Test
    void rejectsAnActiveTypoEvenWhenTheCorrectKeyExists() {
        var properties = new SmallRyeConfigBuilder()
                .withProfile("test")
                .withDefaultValues(Map.of(
                        "quarkus.incognito.metrics.enabled", "false",
                        "%test.quarkus.incognito.metrics.enable", "true"))
                .build();

        assertThatThrownBy(() -> IncognitoProducer.validateSwitchNames(properties))
                .isInstanceOf(ConfigurationException.class)
                .hasMessageContaining("Use quarkus.incognito.metrics.enabled");
    }

    @Test
    void leavesUnrelatedKeysAndInactiveProfilesAlone() {
        var properties = new SmallRyeConfigBuilder()
                .withProfile("test")
                .withDefaultValues(Map.of(
                        "quarkus.incognito.other.enable", "true",
                        "quarkus.incognito.metrics.enable", "",
                        "quarkus.incognito.onnx.metrics-enabled", "true",
                        "%prod.quarkus.incognito.onnx.enable", "true"))
                .build();

        IncognitoProducer.validateSwitchNames(properties);
    }
}

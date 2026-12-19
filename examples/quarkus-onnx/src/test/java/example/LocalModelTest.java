package example;

import java.util.Set;

import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class LocalModelTest {

    // Quarkus adds this in-memory backend to its composite registry for the test.
    @Singleton
    static class LocalRegistry extends SimpleMeterRegistry {}

    @Inject
    LocalRegistry registry;

    @Inject
    Pseudonymizer pseudonymizer;

    @Inject
    @ConfigProperty(name = "quarkus.incognito.onnx.model")
    String model;

    @Test
    void protectsNamesWithLocalInferenceAndBoundedMetrics() {
        switch (model) {
            case "pii-br" -> check(
                    "Meu nome é João da Silva, meu CPF é 123.456.789-00 e meu e-mail é teste@example.org.",
                    "Meu nome é <PERSON>, meu CPF é <CPF> e meu e-mail é <EMAIL>.", 3);
            case "pii-distilbert-en" -> check(
                    "My name is Casey Miller and my email is casey@example.org.",
                    "My name is <PERSON> and my email is <EMAIL>.", 2);
            default -> throw new AssertionError("Unknown model");
        }
    }

    private void check(String input, String expected, int spans) {
        try (var scope = new Scope()) {
            var result = pseudonymizer.protect(scope, input);
            assertEquals(spans, result.tokens().size());
            assertEquals(expected, result.text().replaceAll(":[0-9a-f]{32}>", ">"));
            assertEquals(input, scope.restore(result.text(), Set.copyOf(result.tokens())));
        }

        var profile = Tags.of("profile", "balanced");
        var onnx = Tags.of("model", model);
        var success = onnx.and("outcome", "success");
        assertEquals(1, registry.get("incognito.detection").tags(profile.and("outcome", "matched")).timer().count());
        assertEquals(spans, registry.get("incognito.detection.spans").tags(profile).counter().count());
        assertEquals(1, registry.get("incognito.onnx.attempts").tags(success).counter().count());
        assertEquals(1, registry.get("incognito.onnx.wait").tags(success).timer().count());
        assertEquals(1, registry.get("incognito.onnx.execution").tags(success).timer().count());
        assertEquals(spans, registry.get("incognito.onnx.detections").tags(onnx).counter().count());
        assertEquals(0, registry.get("incognito.onnx.active").tags(onnx).gauge().value());
        assertEquals(0, registry.get("incognito.onnx.pending").tags(onnx).gauge().value());

        var allowed = Set.of(Tag.of("profile", "balanced"), Tag.of("model", model),
                Tag.of("outcome", "matched"), Tag.of("outcome", "empty"), Tag.of("outcome", "error"),
                Tag.of("outcome", "success"), Tag.of("outcome", "queue_full"), Tag.of("outcome", "timeout"),
                Tag.of("outcome", "interrupted"), Tag.of("outcome", "closed"));
        for (var meter : registry.getMeters()) {
            if (meter.getId().getName().startsWith("incognito.")) {
                assertTrue(allowed.containsAll(meter.getId().getTags()), "Unexpected Incognito tag");
            }
        }
    }

    @Test
    void runsWithoutSpring() {
        var loader = getClass().getClassLoader();
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("org.springframework.context.ApplicationContext"));
    }
}

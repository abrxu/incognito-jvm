package example;

import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import incognito.boot.DetectionRule;
import incognito.boot.Pseudonymizer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootApplication(proxyBeanMethods = false)
class LocalProtectionTest {

    @Bean
    DetectionRule stockLots() {
        return new DetectionRule(Detector.pattern("LOT", Pattern.compile("\\bLOT-[A-Z]{3}\\b")));
    }

    @Test
    void combinesPropertiesBuiltInRulesAndAnApplicationBean() {
        try (var app = SpringApplication.run(LocalProtectionTest.class); var scope = new Scope()) {
            var service = app.getBean(Pseudonymizer.class);
            var candidate = service.protect(scope, "EMP-1234, demo@example.org, LOT-ABC.");
            assertTrue(candidate.text().matches(
                    "<BADGE:[0-9a-f]{32}>, <EMAIL:[0-9a-f]{32}>, <LOT:[0-9a-f]{32}>[.]"));
        }
    }

    @Test
    void omitsAiInferenceAndRegistryClassesFromTheConsumerClasspath() {
        var loader = getClass().getClassLoader();
        for (String type : List.of("incognito.springai.ProtectedChat",
                "org.springframework.ai.chat.model.ChatModel", "org.springframework.ai.chat.client.ChatClient",
                "org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration",
                "org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration",
                "incognito.onnx.PtBrDetector", "ai.onnxruntime.OrtEnvironment",
                "io.micrometer.core.instrument.MeterRegistry")) {
            assertNull(loader.getResource(type.replace('.', '/') + ".class"), type);
        }
    }
}

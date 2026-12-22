package example;

import java.util.List;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.ModelProvider;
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

    @Bean
    ModelProvider companyModels() {
        return new ModelProvider() {
            @Override
            public String name() {
                return "company";
            }

            @Override
            public Detector detector(String model) {
                if (!"pii-v2".equals(model)) {
                    throw new IllegalArgumentException("Unknown company model");
                }
                // A deterministic stand-in for the company's local inference engine.
                return Detector.pattern("CONTRACTOR", Pattern.compile("\\bCTR-[0-9]{4}\\b"));
            }
        };
    }

    @Test
    void selectsACompanyModelAlongsideSpanishAndDomainRules() {
        try (var app = SpringApplication.run(LocalProtectionTest.class,
                "--incognito.profile=balanced",
                "--incognito.spanish.enabled=true",
                "--incognito.model.provider=company",
                "--incognito.model.name=pii-v2"); var scope = new Scope()) {
            var service = app.getBean(Pseudonymizer.class);
            var candidate = service.protect(scope, "Me llamo Luz. CTR-4821, EMP-1234, demo@example.org, LOT-ABC.");
            assertTrue(candidate.text().matches("Me llamo <PERSON:[0-9a-f]{32}>[.] <CONTRACTOR:[0-9a-f]{32}>, "
                    + "<BADGE:[0-9a-f]{32}>, <EMAIL:[0-9a-f]{32}>, <LOT:[0-9a-f]{32}>[.]"));
        }
    }

    @Test
    void combinesPropertiesBuiltInRulesAndAnApplicationBean() {
        try (var app = SpringApplication.run(LocalProtectionTest.class); var scope = new Scope()) {
            var service = app.getBean(Pseudonymizer.class);
            var candidate = service.protect(scope, "CTR-4821, EMP-1234, demo@example.org, LOT-ABC.");
            assertTrue(candidate.text().matches(
                    "CTR-4821, <BADGE:[0-9a-f]{32}>, <EMAIL:[0-9a-f]{32}>, <LOT:[0-9a-f]{32}>[.]"));
        }
    }

    @Test
    void omitsAiInferenceAndRegistryClassesFromTheConsumerClasspath() {
        var loader = getClass().getClassLoader();
        for (String type : List.of("incognito.springai.ProtectedChat",
                "org.springframework.ai.chat.model.ChatModel", "org.springframework.ai.chat.client.ChatClient",
                "org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration",
                "org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration",
                "incognito.onnx.PtBrDetector", "incognito.setup.ModelSetup", "ai.onnxruntime.OrtEnvironment",
                "io.micrometer.core.instrument.MeterRegistry")) {
            assertNull(loader.getResource(type.replace('.', '/') + ".class"), type);
        }
    }
}

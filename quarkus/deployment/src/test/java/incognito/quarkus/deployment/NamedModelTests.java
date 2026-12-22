package incognito.quarkus.deployment;

import java.util.regex.Pattern;

import incognito.Detector;
import incognito.ModelProvider;
import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class NamedModelTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(ProjectProvider.class))
            .overrideConfigKey("quarkus.incognito.spanish.enabled", "true")
            .overrideConfigKey("quarkus.incognito.profile", "balanced")
            .overrideConfigKey("quarkus.incognito.model.provider", "company")
            .overrideConfigKey("quarkus.incognito.model.name", "projects-v2");

    @Singleton
    static class ProjectProvider implements ModelProvider {
        int opens;

        @Override
        public String name() {
            return "company";
        }

        @Override
        public Detector detector(String model) {
            assertThat(model).isEqualTo("projects-v2");
            opens++;
            return Detector.pattern("PROJECT", Pattern.compile("Bluebird"));
        }
    }

    @Inject
    ProjectProvider provider;

    @Inject
    Pseudonymizer pseudonymizer;

    @Test
    void resolvesOnceAtStartupAndProtectsWithBothTheModelAndRules() {
        assertThat(provider.opens).isOne();
        try (var scope = new Scope()) {
            var text = pseudonymizer.protect(scope, "Bluebird for demo@example.org, DNI: 12345678Z").text();
            assertThat(text).matches("<PROJECT:[0-9a-f]{32}> for <EMAIL:[0-9a-f]{32}>, DNI: <DOCUMENT:[0-9a-f]{32}>");
            pseudonymizer.protect(scope, "Bluebird");
        }
        assertThat(provider.opens).isOne();
    }
}

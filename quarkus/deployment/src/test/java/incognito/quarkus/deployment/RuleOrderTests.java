package incognito.quarkus.deployment;

import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import incognito.Detector;
import incognito.Scope;
import incognito.quarkus.DetectionRule;
import incognito.quarkus.Pseudonymizer;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.common.annotation.Identifier;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class RuleOrderTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClasses(BadgeRule.class, ProjectRule.class))
            .setLogRecordPredicate(record -> DetectionRule.class.getName().equals(record.getLoggerName()))
            .assertLogRecords(records -> assertThat(records).extracting(LogRecord::getMessage)
                    .containsExactly("Project", "Badge"));

    @Dependent
    @Priority(10)
    static class BadgeRule implements DetectionRule {
        @Override
        public Detector detector() {
            Logger.getLogger(DetectionRule.class.getName()).info("Badge");
            return Detector.pattern("BADGE", Pattern.compile("BDG-42"));
        }
    }

    @Dependent
    @Identifier("projects")
    @Priority(20)
    static class ProjectRule implements DetectionRule {
        @Override
        public Detector detector() {
            Logger.getLogger(DetectionRule.class.getName()).info("Project");
            return Detector.pattern("PROJECT", Pattern.compile("Bluebird"));
        }
    }

    @Inject
    Pseudonymizer pseudonymizer;

    @Test
    void includesQualifiedRulesAndResolvesEachDetectorOnceInPriorityOrder() {
        try (var scope = new Scope()) {
            var result = pseudonymizer.protect(scope, "BDG-42 for Bluebird");
            assertThat(result.text()).matches("<BADGE:[0-9a-f]{32}> for <PROJECT:[0-9a-f]{32}>");
        }
    }
}

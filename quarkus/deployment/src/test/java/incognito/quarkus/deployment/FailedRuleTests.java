package incognito.quarkus.deployment;

import java.util.logging.LogRecord;
import java.util.logging.Logger;

import incognito.Detector;
import incognito.quarkus.DetectionRule;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.Dependent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class FailedRuleTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(FailingRule.class))
            .assertException(failure -> assertThat(failure).hasStackTraceContaining("Cannot create detector"))
            .setLogRecordPredicate(record -> FailingRule.class.getName().equals(record.getLoggerName()))
            .assertLogRecords(records -> assertThat(records).extracting(LogRecord::getMessage)
                    .containsExactly("Closed rule"));

    @Dependent
    static class FailingRule implements DetectionRule {
        @Override
        public Detector detector() {
            throw new IllegalStateException("Cannot create detector");
        }

        @PreDestroy
        void close() {
            Logger.getLogger(FailingRule.class.getName()).info("Closed rule");
        }
    }

    @Test
    void destroysTheDependentRuleWhenItsDetectorFails() {
        fail("Rule failure must abort startup.");
    }
}

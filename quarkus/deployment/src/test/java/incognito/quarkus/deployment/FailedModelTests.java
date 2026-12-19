package incognito.quarkus.deployment;

import java.util.logging.LogRecord;
import java.util.logging.Logger;

import incognito.Detector;
import incognito.ModelProvider;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.Dependent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class FailedModelTests {

    @RegisterExtension
    static final QuarkusExtensionTest application = new QuarkusExtensionTest()
            .withApplicationRoot(archive -> archive.addClass(FailingProvider.class))
            .overrideConfigKey("quarkus.incognito.profile", "balanced")
            .overrideConfigKey("quarkus.incognito.model.provider", "company")
            .overrideConfigKey("quarkus.incognito.model.name", "projects-v2")
            .assertException(failure -> assertThat(failure).hasStackTraceContaining("Cannot open model"))
            .setLogRecordPredicate(record -> FailingProvider.class.getName().equals(record.getLoggerName()))
            .assertLogRecords(records -> assertThat(records).extracting(LogRecord::getMessage)
                    .containsExactly("Closed provider"));

    @Dependent
    static class FailingProvider implements ModelProvider {
        @Override
        public String name() {
            return "company";
        }

        @Override
        public Detector detector(String model) {
            throw new IllegalStateException("Cannot open model");
        }

        @PreDestroy
        void close() {
            Logger.getLogger(FailingProvider.class.getName()).info("Closed provider");
        }
    }

    @Test
    void destroysTheDependentProviderWhenModelStartupFails() {
        fail("Model failure must abort startup.");
    }
}

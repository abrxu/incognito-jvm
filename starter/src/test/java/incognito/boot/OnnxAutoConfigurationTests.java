package incognito.boot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import incognito.Detector;
import incognito.onnx.EnglishDetector;
import incognito.onnx.PtBrDetector;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OnnxAutoConfigurationTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OnnxAutoConfiguration.class));

    @Test
    void doesNotLoadWeightsByDefault() {
        runner.run(context -> assertThat(context).doesNotHaveBean(Detector.class));
    }

    @Test
    void validatesRulesBeforeAttemptingAnAutomaticInstall(@TempDir Path directory) throws Exception {
        var file = Files.createFile(directory.resolve("not-a-directory"));
        runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.download-mode=auto",
                        "spring.incognito.onnx.directory=" + file,
                        "spring.incognito.rules[0].type=LOT", "spring.incognito.rules[0].pattern=*")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("spring.incognito.rules[0].pattern"));
    }

    @Test
    void globalSwitchTakesPrecedence() {
        runner.withPropertyValues("spring.incognito.enabled=false", "spring.incognito.onnx.enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(Detector.class));
    }

    @Test
    void refusesSilentFallbackIfTheOptionalModuleIsMissing() {
        runner.withClassLoader(new FilteredClassLoader("incognito.onnx"))
                .withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.metrics-enabled=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Add incognito-onnx before enabling spring.incognito.onnx"));
    }

    @Test
    void refusesEnglishModelIfTheOptionalModuleIsMissing() {
        runner.withClassLoader(new FilteredClassLoader("incognito.onnx"))
                .withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=pii-distilbert-en")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Add incognito-onnx before enabling spring.incognito.onnx"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pii-br", "pii-distilbert-en"})
    void looksInTheSetupCacheOfflineByDefault(String model, @TempDir Path home) {
        runner.withSystemProperties("user.home=" + home)
                .withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=" + model)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasStackTraceContaining("spring.incognito.onnx.download-mode")
                        .hasRootCauseMessage("Model missing in offline mode: " + model + " at "
                                + home.resolve(".cache/incognito/models").resolve(model)));
        assertThat(home).isEmptyDirectory();
    }

    @Test
    void additionalRulesKeepOnnxAutoConfigurationActive(@TempDir Path home) {
        runner.withSystemProperties("user.home=" + home).withPropertyValues("spring.incognito.onnx.enabled=true")
                .withBean(DetectionRule.class, () -> new DetectionRule(Detector.baseline()))
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause().hasMessageContaining("Model missing in offline mode: pii-br"));
    }

    @Test
    void unavailableMetricsDoNotMaskMissingModelConfiguration(@TempDir Path home) {
        var enabled = runner.withSystemProperties("user.home=" + home)
                .withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.metrics-enabled=true");
        var ambiguous = enabled.withBean("first", MeterRegistry.class, SimpleMeterRegistry::new, bean -> bean.setPrimary(true))
                .withBean("second", MeterRegistry.class, SimpleMeterRegistry::new, bean -> bean.setPrimary(true));
        var noMicrometer = enabled.withClassLoader(new FilteredClassLoader("io.micrometer.core"));
        for (var configuration : List.of(enabled, ambiguous, noMicrometer)) {
            configuration.run(context -> assertThat(context.getStartupFailure())
                    .rootCause().hasMessageContaining("Model missing in offline mode: pii-br"));
        }
    }

    @Test
    void failedStartupReleasesSessionGaugesFromTheParentRegistry(@TempDir Path home) {
        new ApplicationContextRunner().withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(parent -> {
            var registry = parent.getBean(MeterRegistry.class);
            runner.withParent(parent).withSystemProperties("user.home=" + home)
                    .withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.metrics-enabled=true")
                    .run(context -> assertThat(context.getStartupFailure())
                            .rootCause().hasMessageContaining("Model missing in offline mode: pii-br"));
            assertThat(registry.find("incognito.onnx.detections").counter()).isNotNull();
            assertThat(registry.find("incognito.onnx.active").gauge()).isNull();
            assertThat(registry.find("incognito.onnx.pending").gauge()).isNull();
        });
    }

    @Test
    void closingAndReopeningMonitoringRetainsOnlyCumulativeMetersInTheParent() {
        new ApplicationContextRunner().withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(parent -> {
            var registry = parent.getBean(MeterRegistry.class);
            var monitoring = new ApplicationContextRunner().withParent(parent)
                    .withUserConfiguration(SettingsOnly.class, OnnxAutoConfiguration.Metrics.class)
                    .withPropertyValues("spring.incognito.onnx.metrics-enabled=true");
            for (int session = 1; session <= 2; session++) {
                monitoring.run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(registry.get("incognito.onnx.active").gauge().value()).isZero();
                    assertThat(registry.get("incognito.onnx.pending").gauge().value()).isZero();
                    registry.get("incognito.onnx.detections").counter().increment();
                    registry.get("incognito.onnx.wait").tag("outcome", "success").timer().record(Duration.ZERO);
                });
                assertThat(registry.find("incognito.onnx.active").gauge()).isNull();
                assertThat(registry.find("incognito.onnx.pending").gauge()).isNull();
                assertThat(registry.get("incognito.onnx.detections").counter().count()).isEqualTo(session);
                assertThat(registry.get("incognito.onnx.wait").tag("outcome", "success").timer().count()).isEqualTo(session);
            }
        });
    }

    @Test
    void refusesUnknownDownloadMode() {
        runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.download-mode=always")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Set spring.incognito.onnx.download-mode to offline or auto"));
    }

    @Test
    void resolvesDirectoryPlaceholdersBeforeProvisioning(@TempDir Path root) throws Exception {
        // Even a regression must not attempt a real download.
        var literal = Files.createFile(root.resolve("${incognito.test.unset}"));
        var enabled = runner.withPropertyValues("spring.incognito.onnx.enabled=true");
        enabled.withPropertyValues("spring.incognito.onnx.download-mode=auto",
                        "spring.incognito.onnx.directory=" + literal)
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("Could not resolve placeholder 'incognito.test.unset'"));
        var cache = root.resolve("models");
        enabled.withPropertyValues("spring.incognito.onnx.directory=${incognito.test.unset:" + cache + "}")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Model missing in offline mode: pii-br at " + cache));
    }

    @Test
    void rejectsAutoDownloadConflictsBeforeOpeningFiles(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("unrelated"), "keep");
        var auto = runner.withPropertyValues("spring.incognito.onnx.enabled=true",
                "spring.incognito.onnx.download-mode=auto", "spring.incognito.onnx.directory=" + directory);
        auto.withPropertyValues("spring.incognito.model.provider=custom", "spring.incognito.model.name=v2")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("spring.incognito.model.provider conflicts with spring.incognito.onnx.enabled"));
        auto.withPropertyValues("spring.incognito.profile=performance")
                .run(context -> assertThat(context.getStartupFailure()).rootCause()
                        .hasMessageContaining("spring.incognito.onnx.download-mode=auto requires"));
    }

    @Test
    void rejectsUnsupportedModelSelection() {
        runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=unknown")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseMessage("Set spring.incognito.onnx.model to pii-br or pii-distilbert-en"));
    }

    @Test
    void rejectsNonPositiveConcurrencyBeforeLoadingTheModel() {
        for (int limit : List.of(0, -1)) {
            runner.withPropertyValues("spring.incognito.onnx.enabled=true",
                            "spring.incognito.onnx.max-concurrent-inferences=" + limit)
                    .run(context -> assertThat(context.getStartupFailure()).hasRootCauseMessage(
                            "Set spring.incognito.onnx.max-concurrent-inferences to a positive integer"));
        }
    }

    @EnableConfigurationProperties(OnnxAutoConfiguration.Settings.class)
    static class SettingsOnly {}

    @Test
    void bindsThreadCountsWithoutModelFiles() {
        var settings = new ApplicationContextRunner().withUserConfiguration(SettingsOnly.class);
        settings.run(context -> assertThat(context.getBean(OnnxAutoConfiguration.Settings.class).intraOpThreads())
                .isEqualTo(2));
        settings.withPropertyValues("spring.incognito.onnx.intra-op-threads=1")
                .run(context -> assertThat(context.getBean(OnnxAutoConfiguration.Settings.class).intraOpThreads())
                        .isOne());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pii-br", "pii-distilbert-en"})
    void rejectsNonPositiveThreadCountsBeforeLoadingTheModel(String model) {
        for (int count : List.of(0, -1)) {
            runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=" + model,
                            "spring.incognito.onnx.intra-op-threads=" + count)
                    .run(context -> assertThat(context.getStartupFailure()).hasRootCauseMessage(
                            "Set spring.incognito.onnx.intra-op-threads to a positive integer"));
        }
    }

    @Test
    void rejectsNegativeQueueSettingsBeforeLoadingTheModel() {
        var enabled = runner.withPropertyValues("spring.incognito.onnx.enabled=true");
        enabled.withPropertyValues("spring.incognito.onnx.max-pending-inferences=-1")
                .run(context -> assertThat(context.getStartupFailure()).hasRootCauseMessage(
                        "Set spring.incognito.onnx.max-pending-inferences to a nonnegative integer"));
        enabled.withPropertyValues("spring.incognito.onnx.queue-timeout=-1ms")
                .run(context -> assertThat(context.getStartupFailure()).hasRootCauseMessage(
                        "Set spring.incognito.onnx.queue-timeout to a nonnegative duration"));
    }

    @Test
    void existingSettingsConstructorsKeepSerialInference() {
        var path = Path.of("models");
        assertThat(new OnnxAutoConfiguration.Settings(path).maxConcurrentInferences()).isOne();
        assertThat(new OnnxAutoConfiguration.Settings(path, "pii-distilbert-en").maxConcurrentInferences()).isOne();
        var settings = new OnnxAutoConfiguration.Settings(path, "pii-br", 2);
        assertThat(settings.maxConcurrentInferences()).isEqualTo(2);
        assertThat(settings.maxPendingInferences()).isEqualTo(16);
        assertThat(settings.queueTimeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(settings.metricsEnabled()).isFalse();
        assertThat(settings.downloadMode()).isEqualTo("offline");
        assertThat(settings.intraOpThreads()).isEqualTo(2);
        var previous = new OnnxAutoConfiguration.Settings(path, "pii-br", 3, 4, Duration.ofMillis(50), true);
        assertThat(previous).isEqualTo(new OnnxAutoConfiguration.Settings(path, "pii-br", 3, 4,
                Duration.ofMillis(50), true, 2));
    }

    @Test
    void missingFilesFailStartup(@TempDir Path directory) {
        for (String model : List.of("pii-br", "pii-distilbert-en")) {
            runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=" + model,
                            "spring.incognito.onnx.directory=" + directory)
                    .run(context -> assertThat(context).hasFailed());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"offline", "auto"})
    void unapprovedArtifactsFailStartup(String mode, @TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("vocab.txt"), "invalid vocabulary");
        Files.writeString(directory.resolve("model_int8.onnx"), "invalid model");
        Files.writeString(directory.resolve("model_quantized.onnx"), "invalid model");
        for (String model : List.of("pii-br", "pii-distilbert-en")) {
            runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=" + model,
                            "spring.incognito.onnx.download-mode=" + mode,
                            "spring.incognito.onnx.directory=" + directory)
                    .run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void honorsUserProvidedDetector() {
        Detector custom = text -> List.of();
        runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.metrics-enabled=true",
                        "spring.incognito.onnx.intra-op-threads=0")
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(Detector.class, () -> custom)
                .run(context -> {
                    assertThat(context.getBean(Detector.class)).isSameAs(custom);
                    assertThat(context.getBean(MeterRegistry.class).getMeters()).isEmpty();
                });
    }

    @Test
    void customDetectorReplacesEnglishModel() {
        Detector custom = text -> List.of();
        runner.withPropertyValues("spring.incognito.onnx.enabled=true", "spring.incognito.onnx.model=pii-distilbert-en")
                .withBean(Detector.class, () -> custom)
                .run(context -> assertThat(context.getBean(Detector.class)).isSameAs(custom));
    }

    private ApplicationContextRunner withDefaultOrSingleThread(int threads) {
        return threads == 2 ? runner : runner.withPropertyValues("spring.incognito.onnx.intra-op-threads=" + threads);
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 1})
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void runsLocalInferenceWithConfiguredModel(int threads) {
        var directory = Path.of(System.getProperty("incognito.ptbr.directory"));
        // Exercise auto mode only on an existing cache, even when a CI path is misconfigured.
        assertThat(directory.resolve("model_int8.onnx")).isRegularFile();
        assertThat(directory.resolve("vocab.txt")).isRegularFile();
        withDefaultOrSingleThread(threads).withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("spring.incognito.onnx.enabled=true",
                        "spring.incognito.onnx.download-mode=auto",
                        "spring.incognito.onnx.max-concurrent-inferences=2",
                        "spring.incognito.onnx.max-pending-inferences=0",
                        "spring.incognito.onnx.queue-timeout=0ms",
                        "spring.incognito.onnx.metrics-enabled=true",
                        "spring.incognito.onnx.directory=" + directory)
                .run(context -> {
                    assertThat(context).hasSingleBean(Detector.class);
                    assertThat(context).hasSingleBean(PtBrDetector.class);
                    var settings = context.getBean(OnnxAutoConfiguration.Settings.class);
                    assertThat(settings.downloadMode()).isEqualTo("auto");
                    assertThat(settings.maxConcurrentInferences()).isEqualTo(2);
                    assertThat(settings.maxPendingInferences()).isZero();
                    assertThat(settings.queueTimeout()).isEqualTo(Duration.ZERO);
                    assertThat(settings.intraOpThreads()).isEqualTo(threads);
                    assertThat(context.getBean(PtBrDetector.class).intraOpThreads()).isEqualTo(threads);
                    var text = "Meu nome é João da Silva, meu CPF é 123.456.789-00 e meu e-mail é teste@example.org.";
                    var hits = context.getBean(Detector.class).detect(text);
                    assertThat(hits).contains(new Detector.Hit("PERSON", 11, 24));
                    assertThat(hits).anyMatch(hit -> hit.type().equals("CPF")
                            && text.substring(hit.start(), hit.end()).equals("123.456.789-00"));
                    var registry = context.getBean(MeterRegistry.class);
                    assertThat(registry.get("incognito.onnx.attempts").tags("model", "pii-br", "outcome", "success")
                            .counter().count()).isEqualTo(1);
                    assertThat(registry.get("incognito.onnx.detections").counter().count()).isEqualTo(hits.size());
                    assertThat(registry.get("incognito.onnx.active").gauge().value()).isZero();
                    assertThat(registry.get("incognito.onnx.pending").gauge().value()).isZero();
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 1})
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void runsEnglishInferenceAndClosesTheManagedDetector(int threads) {
        var managed = new AtomicReference<EnglishDetector>();
        withDefaultOrSingleThread(threads).withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("spring.incognito.onnx.enabled=true",
                        "spring.incognito.onnx.model=pii-distilbert-en",
                        "spring.incognito.onnx.directory=" + System.getProperty("incognito.en.directory"))
                .run(context -> {
                    assertThat(context).hasSingleBean(Detector.class);
                    assertThat(context).hasSingleBean(EnglishDetector.class);
                    var settings = context.getBean(OnnxAutoConfiguration.Settings.class);
                    assertThat(settings).isEqualTo(new OnnxAutoConfiguration.Settings(settings.directory(),
                            "pii-distilbert-en", 1, 16, Duration.ofSeconds(1), false, threads));
                    managed.set(context.getBean(EnglishDetector.class));
                    assertThat(managed.get().intraOpThreads()).isEqualTo(threads);
                    String text = "My name is Casey Miller and my email is casey@example.org.";
                    var hits = managed.get().detect(text);
                    assertThat(hits).anyMatch(hit -> hit.type().equals("PERSON")
                            && text.substring(hit.start(), hit.end()).equals("Casey Miller"));
                    assertThat(hits).anyMatch(hit -> hit.type().equals("EMAIL")
                            && text.substring(hit.start(), hit.end()).equals("casey@example.org"));
                    assertThat(context.getBean(MeterRegistry.class).getMeters()).isEmpty();
                });
        assertThatThrownBy(() -> managed.get().detect("test")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void canCombineBothManagedModels() {
        var portuguese = new AtomicReference<PtBrDetector>();
        var english = new AtomicReference<EnglishDetector>();
        runner.withUserConfiguration(BothModels.class)
                .withPropertyValues("spring.incognito.onnx.enabled=true")
                .run(context -> {
                    portuguese.set(context.getBean(PtBrDetector.class));
                    english.set(context.getBean(EnglishDetector.class));
                    var detector = context.getBean(Detector.class);
                    assertThat(detector).isSameAs(context.getBean("combinedDetector"));
                    var text = "My name is Casey Miller and my CPF is 123.456.789-00.";
                    assertThat(detector.detect(text)).anyMatch(hit -> text.substring(hit.start(), hit.end()).contains("Casey Miller"))
                            .anyMatch(hit -> text.substring(hit.start(), hit.end()).contains("123.456.789-00"));
                });
        assertThatThrownBy(() -> portuguese.get().detect("test")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> english.get().detect("test")).isInstanceOf(IllegalStateException.class);
    }

    @Configuration(proxyBeanMethods = false)
    static class BothModels {

        @Bean(destroyMethod = "close")
        PtBrDetector ptBrDetector() {
            return new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")));
        }

        @Bean(destroyMethod = "close")
        EnglishDetector englishDetector() {
            return new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")));
        }

        @Bean
        @Primary
        Detector combinedDetector(PtBrDetector portuguese, EnglishDetector english) {
            return Detector.combine(portuguese, english);
        }
    }
}

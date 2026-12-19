package incognito.quarkus.deployment;

import incognito.quarkus.IncognitoProducer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import org.jboss.jandex.DotName;

class IncognitoProcessor {

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem("incognito");
    }

    @BuildStep
    AdditionalBeanBuildItem producer() {
        return new AdditionalBeanBuildItem(IncognitoProducer.class);
    }

    @BuildStep
    UnremovableBeanBuildItem meterRegistry() {
        // ArC cannot see the programmatic lookup. Refer to the optional type by name.
        return UnremovableBeanBuildItem.beanTypes(DotName.createSimple("io.micrometer.core.instrument.MeterRegistry"));
    }
}

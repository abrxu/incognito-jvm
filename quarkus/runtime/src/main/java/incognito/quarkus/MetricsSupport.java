package incognito.quarkus;

import incognito.DetectionProfile;
import incognito.Detector;
import incognito.micrometer.DetectionMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ClientProxy;
import io.quarkus.arc.InstanceHandle;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;

final class MetricsSupport implements AutoCloseable {

    private InstanceHandle<MeterRegistry> handle;

    Detector instrument(Detector detector, DetectionProfile profile) {
        var registry = registry();
        return registry == null ? detector : DetectionMetrics.instrument(detector, profile, registry);
    }

    MeterRegistry inferenceRegistry() {
        var registry = registry();
        // The observer must recognize composite registries to preserve gauges owned by their children.
        if (registry instanceof ClientProxy proxy && ApplicationScoped.class.equals(proxy.arc_bean().getScope())) {
            return ClientProxy.unwrap(registry);
        }
        return registry;
    }

    private MeterRegistry registry() {
        if (handle != null) {
            return handle.get();
        }
        Class<MeterRegistry> type;
        try {
            type = MeterRegistry.class;
        }
        catch (NoClassDefFoundError missingMicrometer) {
            return null;
        }
        // ArC returns an empty handle for both unsatisfied and ambiguous lookups.
        var container = Arc.container();
        if (container == null) {
            return null;
        }
        handle = container.instance(type);
        return handle.get();
    }

    @Override
    public void close() {
        var current = handle;
        handle = null;
        // Closing a handle in strict CDI mode would also destroy a shared registry.
        if (current != null && current.getBean() != null && Dependent.class.equals(current.getBean().getScope())) {
            current.destroy();
        }
    }
}

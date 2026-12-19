package incognito;

import java.util.Objects;

/**
 * Application-owned source of local detectors. The selected provider resolves the
 * configured model once during startup. It owns any resources used by the detector
 * and must release them when the provider shuts down.
 */
public interface ModelProvider {
    /** Unique, case-sensitive identifier for configuration. */
    String name();

    /**
     * Supply a thread-safe detector. Reject unknown models instead of substituting a default.
     * The detector receives unredacted text and must return offsets in Java string indices.
     */
    Detector detector(String model);

    /** Resolve exactly one registered provider before opening the selected model. */
    static Detector select(Iterable<? extends ModelProvider> providers, String provider, String model) {
        if (provider == null || provider.isBlank() || model == null || model.isBlank()) {
            throw new IllegalArgumentException("Set both model.provider and model.name");
        }
        ModelProvider selected = null;
        for (var candidate : providers) {
            if (provider.equals(candidate.name())) {
                if (selected != null) {
                    throw new IllegalStateException("Multiple ModelProvider beans match model.provider");
                }
                selected = candidate;
            }
        }
        if (selected == null) {
            throw new IllegalStateException("No ModelProvider matches model.provider");
        }
        return Objects.requireNonNull(selected.detector(model), "ModelProvider must supply a Detector");
    }
}

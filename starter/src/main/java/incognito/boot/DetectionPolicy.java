package incognito.boot;

import incognito.Detector;

/**
 * The detection policy shared by the starter's pseudonymizer and guarded builder.
 * Available when either consumer is configured by the starter.
 */
public interface DetectionPolicy {

    /**
     * Returns the shared profile detector, including configured rules and optional metrics.
     * Pass it to reviewed chat calls and streams. The application still owns approval.
     */
    Detector detector();
}

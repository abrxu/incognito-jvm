package incognito.quarkus;

import incognito.Detector;

/** A CDI bean contributing an additional detector to every detection profile. */
@FunctionalInterface
public interface DetectionRule {

    /** Called at startup. The returned detector must support concurrent calls. */
    Detector detector();
}

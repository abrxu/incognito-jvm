package incognito.boot;

import java.util.Objects;

import incognito.Detector;

public record DetectionRule(Detector detector) {

    public DetectionRule {
        Objects.requireNonNull(detector, "detector");
    }
}

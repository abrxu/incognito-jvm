package incognito.quarkus.deployment;

import incognito.Detector;
import incognito.quarkus.DetectionRule;
import jakarta.enterprise.context.Dependent;

@Dependent
class UnexpectedRule implements DetectionRule {
    UnexpectedRule() {
        throw new IllegalStateException("The application rule should not be created");
    }

    @Override
    public Detector detector() {
        return Detector.baseline();
    }
}

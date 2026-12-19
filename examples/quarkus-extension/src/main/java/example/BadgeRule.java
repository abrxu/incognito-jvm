package example;

import java.util.regex.Pattern;

import incognito.Detector;
import incognito.quarkus.DetectionRule;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class BadgeRule implements DetectionRule {
    @Override
    public Detector detector() {
        return Detector.pattern("BADGE", Pattern.compile("\\bEMP-[0-9]{4}\\b"));
    }
}

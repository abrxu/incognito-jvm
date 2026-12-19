package example;

import java.util.regex.Pattern;

import incognito.Detector;
import incognito.ModelProvider;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class CompanyModels implements ModelProvider {
    @Override
    public String name() {
        return "company";
    }

    @Override
    public Detector detector(String model) {
        if (!"pii-v2".equals(model)) {
            throw new IllegalArgumentException("Unknown company model");
        }
        // A deterministic stand-in for a local engine that recognizes contractor badges.
        return Detector.pattern("BADGE", Pattern.compile("\\bCTR-[0-9]{4}\\b"));
    }
}

package example;

import java.util.function.Consumer;

import incognito.Detector;
import incognito.Scope;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class ReminderService {

    private final Detector detector = Detector.baseline();

    public void send(String request, Consumer<String> provider) {
        try (var scope = new Scope()) {
            var candidate = scope.detectAndProtect(request, detector);
            if (candidate.tokens().size() != 1 || !candidate.text().matches("Send to <EMAIL:[0-9a-f]{32}>[.]")) {
                throw new IllegalArgumentException("Unexpected reminder format");
            }
            provider.accept(candidate.text());
        }
    }
}

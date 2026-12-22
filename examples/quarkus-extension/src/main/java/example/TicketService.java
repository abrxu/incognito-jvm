package example;

import java.util.Set;
import java.util.function.Function;

import incognito.Scope;
import incognito.quarkus.Pseudonymizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class TicketService {

    @Inject
    Pseudonymizer pseudonymizer;

    public String forward(String request, Function<String, String> queue) {
        try (var scope = new Scope()) {
            var candidate = pseudonymizer.protect(scope, request);
            if (!approved(candidate)) {
                throw new IllegalArgumentException("Unexpected ticket format");
            }

            var ticket = candidate.tokens().getFirst();
            var receipt = queue.apply(candidate.text());
            if (!("OK " + ticket).equals(receipt)) {
                throw new IllegalArgumentException("Unexpected queue receipt");
            }
            return scope.restore(receipt, Set.of(ticket));
        }
    }

    private static boolean approved(Scope.ProtectedText candidate) {
        var tokens = candidate.tokens();
        if ((tokens.size() != 3 && tokens.size() != 4) || !tokens.get(0).matches("<TICKET:[0-9a-f]{32}>")
                || !tokens.get(1).matches("<BADGE:[0-9a-f]{32}>")
                || !tokens.get(2).matches("<EMAIL:[0-9a-f]{32}>")) {
            return false;
        }
        // Match the entire message against the exact tokens issued for this request.
        var fields = tokens.toArray();
        if (tokens.size() == 4) {
            return tokens.get(3).matches("<DOCUMENT:[0-9a-f]{32}>")
                    && candidate.text().equals("Envía %s de %s a %s, DNI: %s.".formatted(fields));
        }
        return candidate.text().equals("Encaminhe %s de %s para %s.".formatted(fields))
                || candidate.text().equals("Forward %s from %s to %s.".formatted(fields));
    }
}

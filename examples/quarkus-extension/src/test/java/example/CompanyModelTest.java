package example;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@TestProfile(CompanyModelTest.Company.class)
class CompanyModelTest {
    public static class Company implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.incognito.profile", "balanced",
                    "quarkus.incognito.model.provider", "company",
                    "quarkus.incognito.model.name", "pii-v2");
        }
    }

    @Inject
    TicketService tickets;

    @Test
    void protectsContractorBadgesWithTheSelectedCompanyModel() {
        var receipt = tickets.forward("Forward TKT-4821 from CTR-2734 to demo@example.org.", message -> {
            assertTrue(message.matches(
                    "Forward <TICKET:[0-9a-f]{32}> from <BADGE:[0-9a-f]{32}> to <EMAIL:[0-9a-f]{32}>[.]"));
            return "OK " + message.split(" ")[1];
        });
        assertEquals("OK TKT-4821", receipt);
    }
}

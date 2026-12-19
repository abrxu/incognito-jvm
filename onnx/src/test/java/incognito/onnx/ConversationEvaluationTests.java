package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationEvaluationTests {

    private static final Pattern OWNER = Pattern.compile("⟦([A-Z_]+)#([a-z0-9?]+):");
    static final Pattern TOKEN = Pattern.compile("<([A-Z][A-Z0-9_]{0,47}):[0-9a-f]{32}>");
    private static final List<String> DOMAINS = List.of("benefits", "delivery", "university", "lodging", "insurance");

    private record Message(Corpus.Example row, List<String> owners) {
        List<IdentityBinding> bindings() {
            var result = new ArrayList<IdentityBinding>();
            for (int i = 0; i < owners.size(); i++) {
                var hit = row.expected().get(i);
                var owner = owners.get(i);
                if (!owner.equals("?")) {
                    result.add(hit.type().equals("PERSON")
                            ? IdentityBinding.person(hit.start(), hit.end(), owner)
                            : IdentityBinding.attribute(hit.type(), hit.start(), hit.end(), owner, "USES"));
                }
            }
            return List.copyOf(result);
        }
    }

    private static List<Message> messages(String domain) throws IOException {
        var messages = new ArrayList<Message>();
        for (var line : Files.readAllLines(Path.of("src/test/resources/conversations", domain + ".txt"))) {
            var owners = OWNER.matcher(line).results().map(match -> match.group(2)).toList();
            var row = Corpus.parse(domain, messages.size() + 1, OWNER.matcher(line).replaceAll("⟦$1:"));
            assertThat(owners).hasSize(row.expected().size());
            messages.add(new Message(row, owners));
        }
        return messages;
    }

    @Test
    void validatesIndependentThreadsAndLocalAnchors() throws IOException {
        int labels = 0;
        int anchors = 0;
        for (var domain : DOMAINS) {
            var rows = messages(domain);
            assertThat(rows).hasSize(6);
            for (var message : rows) {
                labels += message.row().expected().size();
                anchors += message.bindings().size();
            }
        }
        assertThat(labels).isEqualTo(52);
        assertThat(anchors).isEqualTo(51);
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void comparesLocalInferenceWithAndWithoutTrustedApplicationAnchors() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            var detector = DetectionProfile.BALANCED.detector(model);
            for (boolean trusted : List.of(false, true)) {
                var scores = new Corpus.Scores();
                for (var domain : DOMAINS) {
                    try (var conversation = new Conversation()) {
                        evaluate(conversation, detector, domain, trusted, scores);
                    }
                }
                System.out.printf("trusted=%s %s%n", trusted, scores);
                assertThat(scores.expected).isEqualTo(52);
                assertThat(scores.full).isEqualTo(52);
                assertThat(scores.exact).isEqualTo(52);
                assertThat(scores.predicted).isEqualTo(52);
                assertThat(scores.leakedExamples).isZero();
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void keepsExtendedClaimSeparateFromShortThreads() throws IOException {
        var claim = messages("claims");
        assertThat(claim).hasSize(24);
        assertThat(claim.stream().mapToInt(row -> row.bindings().size()).sum()).isEqualTo(29);
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            var detector = DetectionProfile.BALANCED.detector(model);
            for (boolean trusted : List.of(false, true)) {
                var scores = new Corpus.Scores();
                try (var conversation = new Conversation()) {
                    evaluate(conversation, detector, "claims", trusted, scores);
                    assertThat(conversation.history()).hasSize(24);
                }
                System.out.printf("extended claim trusted=%s %s%n", trusted, scores);
                assertThat(scores.expected).isEqualTo(31);
                assertThat(scores.full).isEqualTo(31);
                assertThat(scores.exact).isEqualTo(31);
                assertThat(scores.predicted).isEqualTo(31);
            }
        }
    }

    private static void checkClaim(Conversation conversation, int turn, String output) {
        var history = conversation.history();
        var customer = conversation.personToken("p1");
        if (turn == 3) {
            String compact = outputToken(history.get(1), "CPF");
            String formatted = outputToken(output, "CPF");
            assertThat(compact).isNotEqualTo(formatted);
            assertThat(conversation.snapshot().edges()).contains(new Scope.Edge(customer, "USES", compact),
                    new Scope.Edge(customer, "USES", formatted));
        }
        if (turn < 5) {
            return;
        }
        var repairShop = conversation.personToken("p2");
        assertThat(customer).isNotEqualTo(repairShop);
        if (turn == 6) {
            var mention = conversation.snapshot().mentions().get(outputToken(output, "PERSON"));
            assertThat(mention.resolved()).isEmpty();
            assertThat(mention.candidates()).containsExactlyInAnyOrder(customer, repairShop);
        }
        if (turn == 7) {
            conversation.confirmByApplicationId(outputToken(history.get(5), "PERSON"), "p2");
        }
        if (turn == 9 || turn == 22) {
            assertThat(outputToken(history.get(turn - 2), "PERSON")).isEqualTo(repairShop);
            assertThat(outputToken(output, "PERSON")).isEqualTo(customer);
        }
        if (turn == 11) {
            conversation.unlink(customer, "USES", outputToken(history.get(9), "EMAIL"));
        }
        if (turn == 13) {
            var stranger = outputToken(output, "PERSON");
            assertThat(stranger).isNotIn(customer, repairShop);
            assertThat(conversation.snapshot().edges()).noneMatch(edge -> edge.source().equals(stranger)
                    || edge.target().equals(stranger));
        }
        if (turn == 19) {
            conversation.unlink(customer, "USES", outputToken(history.get(3), "PHONE"));
            conversation.unlink(customer, "USES", outputToken(history.get(17), "PHONE"));
        }
        if (turn == 24) {
            String currentEmail = outputToken(history.get(10), "EMAIL");
            assertThat(outputToken(output, "EMAIL")).isEqualTo(currentEmail);
            assertThat(conversation.snapshot().mentions().get(outputToken(history.get(5), "PERSON")).resolved())
                    .contains(repairShop);
            var edges = conversation.snapshot().edges();
            for (int previous : List.of(3, 9, 17)) {
                String type = previous == 9 ? "EMAIL" : "PHONE";
                assertThat(edges).doesNotContain(new Scope.Edge(customer, "USES", outputToken(history.get(previous), type)));
            }
            assertThat(edges).contains(new Scope.Edge(customer, "USES", currentEmail),
                    new Scope.Edge(customer, "USES", outputToken(history.get(18), "PHONE")));
        }
    }

    private static void evaluate(Conversation conversation, Detector detector, String domain, boolean trusted,
            Corpus.Scores scores) throws IOException {
        var history = new ArrayList<String>();
        for (var message : messages(domain)) {
            var row = message.row();
            String protectedText;
            try (var turn = conversation.begin()) {
                protectedText = turn.protect(row.text(), detector, trusted ? message.bindings() : List.of());
                turn.commit();
            }
            catch (RuntimeException failure) {
                throw new AssertionError("Rejected " + row + " trusted=" + trusted, failure);
            }
            history.add(protectedText);
            assertThat(conversation.history().equals(history)).as("history at %s", row).isTrue();
            var spans = reconstruct(conversation, row, protectedText);
            boolean trace = Boolean.getBoolean("incognito.trace");
            scores.add(row, spans, trace);
            if (trace) {
                spans.stream().filter(hit -> !row.expected().contains(hit)).forEach(hit ->
                        System.out.printf("%s trusted=%s extra %s [%d,%d)%n", row, trusted,
                                hit.type(), hit.start(), hit.end()));
            }
            if (trusted) {
                checkIdentity(conversation, message, protectedText);
            }
        }
    }

    static List<Detector.Hit> reconstruct(Conversation conversation, Corpus.Example row, String output) {
        var matcher = TOKEN.matcher(output);
        var allowed = new HashSet<String>();
        var hits = new ArrayList<Detector.Hit>();
        int shift = 0;
        while (matcher.find()) {
            var token = matcher.group();
            allowed.add(token);
            int originalLength = conversation.restore(token, Set.of(token)).length();
            int offset = matcher.start() + shift;
            hits.add(new Detector.Hit(matcher.group(1), offset, offset + originalLength));
            shift += originalLength - token.length();
        }
        assertThat(hits).as("masked %s", row).isNotEmpty();
        assertThatThrownBy(() -> conversation.restore(output, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(conversation.restore(output, allowed).equals(row.text())).as("round trip %s", row).isTrue();
        return hits;
    }

    private static void checkIdentity(Conversation conversation, Message message, String output) {
        var row = message.row();
        for (int i = 0; i < message.owners().size(); i++) {
            String owner = message.owners().get(i);
            if (!owner.equals("?") && row.expected().get(i).type().equals("PERSON")) {
                assertThat(output.contains(conversation.personToken(owner))).as("stable person %s", row).isTrue();
            }
        }
        if (row.dataset().equals("claims")) {
            checkClaim(conversation, row.line(), output);
            return;
        }
        if (row.line() < 2) {
            return;
        }
        var first = conversation.personToken("p1");
        var second = conversation.personToken("p2");
        assertThat(first).isNotEqualTo(second);
        if (row.dataset().equals("benefits") && row.line() == 3) {
            var mention = conversation.snapshot().mentions().get(outputToken(output, "PERSON"));
            assertThat(mention.candidates()).containsExactlyInAnyOrder(first, second);
            assertThat(mention.resolved()).isEmpty();
        }
        if (row.dataset().equals("benefits") && row.line() == 4) {
            var token = outputToken(conversation.history().get(2), "PERSON");
            conversation.confirmByApplicationId(token, "p2");
            assertThat(conversation.snapshot().mentions().get(token).resolved()).contains(second);
            assertThat(conversation.restore(token, Set.of(token))).isEqualTo("João");
        }
        if (row.dataset().equals("delivery") && row.line() >= 3) {
            var phone = outputToken(conversation.history().get(1), "PHONE");
            var oldEdge = new Scope.Edge(second, "USES", phone);
            if (row.line() == 4) {
                conversation.unlink(second, "USES", phone);
            }
            var edges = conversation.snapshot().edges();
            assertThat(edges).contains(new Scope.Edge(first, "USES", phone));
            if (row.line() == 3) {
                assertThat(edges).contains(oldEdge);
            }
            else {
                var replacement = outputToken(conversation.history().get(3), "PHONE");
                assertThat(edges).doesNotContain(oldEdge).contains(new Scope.Edge(second, "USES", replacement));
            }
        }
    }

    private static String outputToken(String output, String type) {
        return TOKEN.matcher(output).results().filter(match -> match.group(1).equals(type))
                .findFirst().orElseThrow().group();
    }
}

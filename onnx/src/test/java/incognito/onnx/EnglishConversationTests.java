package incognito.onnx;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

final class EnglishConversationTests {
    private static final Map<String, String> FIXTURES = Map.of(
            "account-recovery", "cd93fa909f81dbe5d98b607b688477bd97a46916fd787644ef6b0a50d6cb7e32",
            "archive", "f90a346168ea16a544504a8d8f705d3d5079057c68c770cbd6bfeba06877b851",
            "fieldwork", "8b026fd63e64a8869f556fb09827070ecd6feff0256165c5745b1074007d3d0b",
            "rehearsal", "27c3a67ceb4dba6355d73c31a4dea53e441b69ce35021478e9fdf03331c2b72a",
            "tenancy", "2f5089055fb1b1976b286a65ed2be0d52fa932e259818d769bd9cd01a8b1d87d");

    private static final Pattern MARKER = Pattern.compile("\\[\\[([A-Z_]+)\\|([^|]+?)(?:\\|([^\\]]+))?\\]\\]");
    private static final Pattern TOKEN = Pattern.compile("<[A-Z][A-Z0-9_]{0,47}:[0-9a-f]{32}>");

    private record Gold(String type, int start, int end, String directive) {
        boolean control() {
            return type.equals("CONTROL");
        }

        boolean anchor() {
            return directive.startsWith("person:") || directive.startsWith("attribute:");
        }

        boolean pending() {
            return directive.startsWith("pending:");
        }

        IdentityBinding binding() {
            String[] parts = directive.split(":");
            return parts[0].equals("person")
                    ? IdentityBinding.person(start, end, parts[1])
                    : IdentityBinding.attribute(type, start, end, parts[1], parts[2]);
        }
    }

    private record Message(String text, List<Gold> gold) {
        List<IdentityBinding> bindings() {
            return gold.stream().filter(Gold::anchor).map(Gold::binding).toList();
        }
    }

    private record ProtectedSpan(int start, int end, String token) {}

    private record Protection(List<ProtectedSpan> spans, boolean[] covered) {}

    private enum Coverage {
        FULL, PARTIAL, MISSED
    }

    private static final class Counts {
        private final int[] values = new int[Coverage.values().length];

        void add(Coverage coverage) {
            values[coverage.ordinal()]++;
        }

        void add(Counts other) {
            for (int i = 0; i < values.length; i++) {
                values[i] += other.values[i];
            }
        }

        int full() {
            return values[Coverage.FULL.ordinal()];
        }

        int total() {
            return Arrays.stream(values).sum();
        }

        @Override
        public String toString() {
            return values[0] + "/" + values[1] + "/" + values[2];
        }
    }

    private static final class Results {
        final Counts all = new Counts();
        final Counts anchors = new Counts();
        final Counts other = new Counts();
        final Map<String, Counts> types = new LinkedHashMap<>();
        final List<String> diagnostics = new ArrayList<>();
        int turnsScored;
        int controlSpans;
        int controlOverlaps;
        int cleanTurns;
        int cleanTurnsWithCoverage;
        int turnsWithOutsideGoldCoverage;
        int committed;
        int noDetections;
        int rejected;

        void score(Message message, boolean[] covered) {
            turnsScored++;
            boolean[] expected = new boolean[covered.length];
            for (Gold gold : message.gold()) {
                Coverage coverage = coverage(covered, gold.start(), gold.end());
                if (gold.control()) {
                    controlSpans++;
                    if (coverage != Coverage.MISSED) {
                        controlOverlaps++;
                        diagnostics.add(location(gold) + " control overlap");
                    }
                    continue;
                }
                if (coverage != Coverage.FULL) {
                    diagnostics.add(location(gold) + " " + coverage);
                }
                Arrays.fill(expected, gold.start(), gold.end(), true);
                all.add(coverage);
                (gold.anchor() ? anchors : other).add(coverage);
                types.computeIfAbsent(gold.type(), ignored -> new Counts()).add(coverage);
            }
            if (message.gold().stream().noneMatch(gold -> !gold.control())) {
                cleanTurns++;
                if (any(covered)) {
                    cleanTurnsWithCoverage++;
                }
            }
            for (int i = 0; i < covered.length; i++) {
                if (covered[i] && !expected[i] && !Character.isWhitespace(message.text().charAt(i))) {
                    turnsWithOutsideGoldCoverage++;
                    break;
                }
            }
        }

        private String location(Gold gold) {
            return "turn " + turnsScored + " " + gold.type() + "[" + gold.start() + "-" + gold.end() + "]";
        }

        void add(Results otherResults) {
            all.add(otherResults.all);
            anchors.add(otherResults.anchors);
            other.add(otherResults.other);
            otherResults.types.forEach((type, counts) ->
                    types.computeIfAbsent(type, ignored -> new Counts()).add(counts));
            controlSpans += otherResults.controlSpans;
            controlOverlaps += otherResults.controlOverlaps;
            cleanTurns += otherResults.cleanTurns;
            cleanTurnsWithCoverage += otherResults.cleanTurnsWithCoverage;
            turnsWithOutsideGoldCoverage += otherResults.turnsWithOutsideGoldCoverage;
            committed += otherResults.committed;
            noDetections += otherResults.noDetections;
            rejected += otherResults.rejected;
        }

        @Override
        public String toString() {
            return "PII=" + all + " anchor-spans=" + anchors + " other-PII=" + other
                    + " controls-hit=" + controlOverlaps + "/" + controlSpans
                    + " clean-turns-hit=" + cleanTurnsWithCoverage + "/" + cleanTurns
                    + " turns-with-outside-gold=" + turnsWithOutsideGoldCoverage
                    + " committed=" + committed + " no-detections=" + noDetections + " rejected=" + rejected;
        }
    }

    private static final class IdentityChecks {
        final Map<String, String> people = new HashMap<>();
        final Map<String, Map<String, String>> names = new HashMap<>();
        final Map<String, String> attributes = new HashMap<>();
        final Set<Scope.Edge> edges = new HashSet<>();
        int verifiedBindings;
        int aliases;
        int sharedAttributes;
        int pendingExpected;
        int pendingVerified;
        int isolatedPairs;

        void score(Message message, Conversation conversation, Protection protection) {
            for (Gold gold : message.gold()) {
                if (gold.anchor() && gold.type().equals("PERSON")) {
                    var binding = gold.binding();
                    String token = exactToken(protection, gold);
                    assertNotNull(token, "A committed trusted person must have an exact token");
                    String id = binding.applicationId();
                    String value = message.text().substring(gold.start(), gold.end());
                    String canonical = conversation.personToken(id);
                    String previous = people.putIfAbsent(id, canonical);
                    assertTrue(previous == null || previous.equals(canonical));
                    assertEquals(people.size(), new HashSet<>(people.values()).size(),
                            "Distinct application identities cannot share person tokens");
                    var byName = names.computeIfAbsent(id, ignored -> new HashMap<>());
                    String priorNameToken = byName.putIfAbsent(value, token);
                    if (priorNameToken != null) {
                        assertEquals(priorNameToken, token);
                    }
                    if (!token.equals(canonical)) {
                        var edge = new Scope.Edge(token, "ALIAS_OF", canonical);
                        if (edges.add(edge)) {
                            aliases++;
                        }
                    }
                    if (previous == null) {
                        assertEquals(canonical, token);
                        if (people.size() > 1) {
                            isolatedPairs++;
                        }
                    }
                    verifiedBindings++;
                }
            }
            for (Gold gold : message.gold()) {
                if (gold.anchor() && !gold.type().equals("PERSON")) {
                    var binding = gold.binding();
                    String token = exactToken(protection, gold);
                    assertNotNull(token, "A committed trusted attribute must have an exact token");
                    String value = message.text().substring(gold.start(), gold.end());
                    String previous = attributes.putIfAbsent(gold.type() + "|" + value, token);
                    if (previous != null) {
                        assertEquals(previous, token, "Equal shared values should reuse the attribute token");
                    }
                    var edge = new Scope.Edge(conversation.personToken(binding.applicationId()), binding.relation(), token);
                    if (edges.add(edge) && previous != null) {
                        sharedAttributes++;
                    }
                    verifiedBindings++;
                }
            }
            var snapshot = conversation.snapshot();
            assertEquals(edges, snapshot.edges(), "Graph cannot acquire untrusted identity relationships");
            for (var mention : snapshot.mentions().values()) {
                assertTrue(new HashSet<>(people.values()).containsAll(mention.candidates()));
                assertTrue(mention.resolved().isEmpty(), "Ambiguous identity cannot resolve without confirmation");
            }
            for (Gold gold : message.gold()) {
                if (gold.pending()) {
                    String token = exactToken(protection, gold);
                    var mention = token == null ? null : snapshot.mentions().get(token);
                    if (mention != null) {
                        var candidates = Arrays.stream(gold.directive().substring("pending:".length()).split(","))
                                .map(people::get).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
                        assertEquals(candidates, mention.candidates());
                        pendingVerified++;
                    }
                }
            }
        }
    }

    @Test
    void fixturesAreFrozen() throws Exception {
        int turns = 0;
        int anchors = 0;
        int pii = 0;
        int ambiguous = 0;
        int controls = 0;
        for (String name : FIXTURES.keySet()) {
            byte[] bytes = fixtureBytes(name);
            assertEquals(FIXTURES.get(name), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            var messages = messages(bytes);
            assertEquals(7, messages.size());
            turns += messages.size();
            for (Message message : messages) {
                pii += (int) message.gold().stream().filter(gold -> !gold.control()).count();
                anchors += message.bindings().size();
                ambiguous += (int) message.gold().stream().filter(Gold::pending).count();
                controls += (int) message.gold().stream().filter(Gold::control).count();
            }
        }
        assertEquals(35, turns);
        assertEquals(49, pii);
        assertEquals(15, anchors);
        assertEquals(3, ambiguous);
        assertEquals(15, controls);
    }

    @Test
    void balancedDetectorAndConversationOnFrozenEnglishThreads() throws Exception {
        String directory = System.getProperty("incognito.en.directory");
        assumeTrue(directory != null && !directory.isBlank(), "Supply -Dincognito.en.directory for local English model");

        var statelessTotal = new Results();
        var unboundTotal = new Results();
        var boundTotal = new Results();
        var tokensAcrossConversations = new HashSet<String>();
        int verifiedBindings = 0;
        int aliases = 0;
        int sharedAttributes = 0;
        int pendingVerified = 0;
        int pendingExpected = 0;
        int isolatedPairs = 0;

        try (var local = new EnglishDetector(Path.of(directory))) {
            Detector detector = DetectionProfile.BALANCED.detector(local);
            for (String name : FIXTURES.keySet().stream().sorted().toList()) {
                var messages = messages(fixtureBytes(name));
                var stateless = new Results();
                for (Message message : messages) {
                    boolean[] covered = new boolean[message.text().length()];
                    for (Detector.Hit hit : detector.detect(message.text())) {
                        Arrays.fill(covered, hit.start(), hit.end(), true);
                    }
                    stateless.score(message, covered);
                }
                var unbound = new Results();
                run(messages, detector, unbound, null, tokensAcrossConversations);
                var bound = new Results();
                var identities = new IdentityChecks();
                run(messages, detector, bound, identities, tokensAcrossConversations);
                statelessTotal.add(stateless);
                unboundTotal.add(unbound);
                boundTotal.add(bound);
                verifiedBindings += identities.verifiedBindings;
                aliases += identities.aliases;
                sharedAttributes += identities.sharedAttributes;
                pendingVerified += identities.pendingVerified;
                pendingExpected += identities.pendingExpected;
                isolatedPairs += identities.isolatedPairs;
                System.out.println(name + " detector " + stateless + " " + stateless.diagnostics);
                System.out.println(name + " conversation " + unbound + " " + unbound.diagnostics);
                System.out.println(name + " trusted " + bound + " " + bound.diagnostics);
            }
        }

        System.out.println("TOTAL detector " + statelessTotal);
        System.out.println("TOTAL conversation " + unboundTotal);
        System.out.println("TOTAL trusted " + boundTotal);
        System.out.println("TYPES detector " + statelessTotal.types);
        System.out.println("TYPES conversation " + unboundTotal.types);
        System.out.println("TYPES trusted " + boundTotal.types);
        System.out.printf("IDENTITIES bindings=%d/%d aliases=%d shared=%d pending=%d/%d isolated-pairs=%d%n",
                verifiedBindings, boundTotal.anchors.total(), aliases, sharedAttributes,
                pendingVerified, pendingExpected, isolatedPairs);

        assertEquals(statelessTotal.all.total(), unboundTotal.all.total());
        assertEquals(statelessTotal.all.total(), boundTotal.all.total());
        assertEquals(35, unboundTotal.committed + unboundTotal.noDetections + unboundTotal.rejected);
        assertEquals(0, unboundTotal.rejected);
        assertEquals(35, boundTotal.committed + boundTotal.noDetections + boundTotal.rejected);
        assertEquals(0, boundTotal.rejected);
        for (Results results : List.of(statelessTotal, unboundTotal, boundTotal)) {
            assertEquals(49, results.all.total());
            assertEquals(49, results.all.full(), "Full coverage regressed: " + results);
            assertTrue(results.controlOverlaps <= 1, "Control overlaps regressed: " + results);
            assertTrue(results.cleanTurnsWithCoverage <= 1, "Clean turns regressed: " + results);
        }
        assertEquals(15, verifiedBindings);
        assertEquals(3, isolatedPairs);
        assertEquals(2, aliases);
        assertEquals(2, sharedAttributes);
        assertEquals(3, pendingExpected);
        assertEquals(pendingExpected, pendingVerified);
    }

    private static void run(List<Message> messages, Detector detector, Results results, IdentityChecks identities,
            Set<String> tokensAcrossConversations) {
        try (var conversation = new Conversation()) {
            var conversationTokens = new HashSet<String>();
            for (Message message : messages) {
                var beforeHistory = conversation.history();
                var beforeGraph = conversation.snapshot();
                Protection protection = new Protection(List.of(), new boolean[message.text().length()]);
                if (identities != null) {
                    identities.pendingExpected += (int) message.gold().stream().filter(Gold::pending).count();
                }
                try (var turn = conversation.begin()) {
                    String protectedText = turn.protect(message.text(), detector,
                            identities == null ? List.of() : message.bindings());
                    turn.commit();
                    protection = inspect(message.text(), protectedText, conversation);
                    protection.spans().forEach(span -> conversationTokens.add(span.token()));
                    assertEquals(beforeHistory.size() + 1, conversation.history().size());
                    assertEquals(protectedText, conversation.history().getLast());
                    assertEquals(beforeHistory, conversation.history().subList(0, beforeHistory.size()));
                    if (identities != null) {
                        identities.score(message, conversation, protection);
                    }
                    else {
                        assertTrue(conversation.snapshot().edges().isEmpty());
                        assertTrue(conversation.snapshot().mentions().isEmpty());
                    }
                    results.committed++;
                }
                catch (Conversation.NoDetectionsException e) {
                    assertEquals(beforeHistory, conversation.history());
                    assertEquals(beforeGraph, conversation.snapshot());
                    results.noDetections++;
                }
                catch (IllegalArgumentException e) {
                    assertNotNull(identities);
                    assertTrue(Set.of("Detection crosses a trusted binding", "Unknown application ID").contains(e.getMessage()),
                            "Unexpected failure: " + e.getMessage());
                    assertEquals(beforeHistory, conversation.history());
                    assertEquals(beforeGraph, conversation.snapshot());
                    results.rejected++;
                }
                results.score(message, protection.covered());
            }
            assertTrue(java.util.Collections.disjoint(tokensAcrossConversations, conversationTokens));
            tokensAcrossConversations.addAll(conversationTokens);
        }
    }

    private static Protection inspect(String raw, String protectedText, Conversation conversation) {
        var spans = new ArrayList<ProtectedSpan>();
        boolean[] covered = new boolean[raw.length()];
        var matcher = TOKEN.matcher(protectedText);
        int previous = 0;
        int rawOffset = 0;
        var allowed = new HashSet<String>();
        while (matcher.find()) {
            String literal = protectedText.substring(previous, matcher.start());
            assertTrue(raw.startsWith(literal, rawOffset));
            rawOffset += literal.length();
            String token = matcher.group();
            String restored = conversation.restore(token, Set.of(token));
            assertTrue(raw.startsWith(restored, rawOffset));
            spans.add(new ProtectedSpan(rawOffset, rawOffset + restored.length(), token));
            Arrays.fill(covered, rawOffset, rawOffset + restored.length(), true);
            allowed.add(token);
            rawOffset += restored.length();
            previous = matcher.end();
        }
        assertEquals(raw.substring(rawOffset), protectedText.substring(previous));
        assertEquals(raw, conversation.restore(protectedText, allowed));
        return new Protection(List.copyOf(spans), covered);
    }

    private static String exactToken(Protection protection, Gold gold) {
        return protection.spans().stream()
                .filter(span -> span.start() == gold.start() && span.end() == gold.end())
                .map(ProtectedSpan::token).findFirst().orElse(null);
    }

    private static Coverage coverage(boolean[] mask, int start, int end) {
        int covered = 0;
        for (int i = start; i < end; i++) {
            if (mask[i]) {
                covered++;
            }
        }
        return covered == 0 ? Coverage.MISSED : covered == end - start ? Coverage.FULL : Coverage.PARTIAL;
    }

    private static boolean any(boolean[] mask) {
        for (boolean value : mask) {
            if (value) {
                return true;
            }
        }
        return false;
    }

    private static byte[] fixtureBytes(String name) throws IOException {
        try (InputStream input = EnglishConversationTests.class.getResourceAsStream("/english-conversations/" + name + ".txt")) {
            return Objects.requireNonNull(input, name).readAllBytes();
        }
    }

    private static List<Message> messages(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8).lines().map(EnglishConversationTests::message).toList();
    }

    static Corpus.Example unboundExample(String dataset, int line, String annotated) {
        var message = message(annotated);
        var spans = message.gold().stream().filter(gold -> !gold.control())
                .map(gold -> new Detector.Hit(gold.type(), gold.start(), gold.end())).toList();
        return new Corpus.Example(dataset, line, message.text(), spans);
    }

    private static Message message(String annotated) {
        var text = new StringBuilder();
        var gold = new ArrayList<Gold>();
        var matcher = MARKER.matcher(annotated);
        int previous = 0;
        while (matcher.find()) {
            text.append(annotated, previous, matcher.start());
            int start = text.length();
            text.append(matcher.group(2));
            gold.add(new Gold(matcher.group(1), start, text.length(), Objects.toString(matcher.group(3), "")));
            previous = matcher.end();
        }
        text.append(annotated.substring(previous));
        assertFalse(text.toString().contains("[["));
        return new Message(text.toString(), List.copyOf(gold));
    }
}

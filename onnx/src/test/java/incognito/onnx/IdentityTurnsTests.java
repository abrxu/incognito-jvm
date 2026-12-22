package incognito.onnx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import incognito.Conversation;
import incognito.DetectionProfile;
import incognito.Detector;
import incognito.IdentityBinding;
import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityTurnsTests {

    static final Pattern OWNER = Pattern.compile("⟦([A-Z_]+)#(a\\+b|[ab]!?|\\?):");

    private record Field(String owner, String type) {}

    @Test
    void aRefusedAliasDisqualifiesOnlyItsOwnerWithinThatThread(@TempDir Path directory) throws IOException {
        var first = directory.resolve("first.txt");
        Files.write(first, List.of("⟦PERSON#a:Maia⟧", "⟦PERSON#a:Rosie⟧", "⟦PERSON#a:Maia⟧",
                "⟦PERSON#b:Maia⟧", "⟦PERSON#?:Sam⟧"));
        var second = directory.resolve("second.txt");
        Files.write(second, List.of("⟦PERSON#a:Maia⟧"));
        Detector detector = text -> text.equals("Rosie") ? List.of()
                : List.of(new Detector.Hit("PERSON", 0, text.length()));
        var scores = new Corpus.Scores();
        try (var chat = new Conversation(); var other = new Conversation()) {
            var people = replay(first, chat, detector, false, scores, 5, 0);
            assertThat(chat.history()).hasSize(4);
            assertThat(people).isEqualTo(new People(1, 2, 3, 4, 1));
            var combined = people.plus(replay(second, other, detector, false, scores, 1, 0));
            assertThat(combined).isEqualTo(new People(2, 3, 4, 5, 1));
            assertThat(scores.full).isEqualTo(5);
            assertThat(scores.expected).isEqualTo(6);
        }
    }

    @Test
    void aRefusedAliasCountsAgainstTheSharedNumberButNotItsReplacement(@TempDir Path directory) throws IOException {
        var file = directory.resolve("correction.txt");
        Files.write(file, List.of("⟦PHONE#a+b:12-34⟧", "⟦PHONE#a!:5678⟧", "⟦PHONE#?:1234⟧",
                "⟦PHONE#b:12-34⟧", "⟦PHONE#?:12-34⟧", "⟦PHONE#a:5678⟧"));
        var thread = new TurnIdentifiers(TurnIdentifiers.previous("PHONE", 1, 3, 4, 5),
                TurnIdentifiers.replacement("PHONE", 2, 6));
        Detector detector = text -> text.equals("1234") ? List.of()
                : List.of(new Detector.Hit("PHONE", 0, text.length()));
        var scores = new Corpus.Scores();
        try (var chat = new Conversation()) {
            replay(file, chat, detector, false, scores, 6, 0, thread);
            assertThat(chat.history().size()).isEqualTo(5);
        }
        assertThat(thread.refused).isOne();
        assertThat(thread.incompleteCommitted).isZero();
        assertThat(thread.previousNumbers()).isEqualTo(new TurnIdentifiers.Coverage(0, 1, 3, 4));
        assertThat(thread.replacementNumbers()).isEqualTo(new TurnIdentifiers.Coverage(1, 1, 2, 2));
        assertThat(thread.repeatedContacts()).isEqualTo(new TurnIdentifiers.Coverage(1, 2, 5, 6));
        assertThat(scores.exact).isEqualTo(5);
    }

    @Test
    void partialMasksFailButAdjacentFragmentsCoverEvenWhenMistyped() {
        var scores = new Corpus.Scores();
        var thread = new TurnIdentifiers(TurnIdentifiers.id("EMAIL", 1, 2), TurnIdentifiers.id("EMAIL", 3));
        for (int i = 1; i <= 3; i++) {
            var row = Corpus.parse("fragments", i, "⟦EMAIL:a@b⟧");
            var start = new Detector.Hit("DOCUMENT", 0, 2);
            var hits = i == 2 ? List.of(start) : List.of(start, new Detector.Hit("PHONE", 2, 3));
            thread.add(row, List.of("a"), scores.add(row, hits, false), true);
        }
        assertThat(thread.all()).isEqualTo(new TurnIdentifiers.Coverage(1, 2, 2, 3));
        assertThat(thread.repeated()).isEqualTo(new TurnIdentifiers.Coverage(0, 1, 1, 2));
        assertThat(thread.incompleteCommitted).isOne();
        assertThat(thread.refused).isZero();
        assertThat(scores.exact).isZero();
    }

    @Test
    void everyAttributeMustHaveExactlyOneAnnotation() {
        var row = Corpus.parse("integrity", 1, "⟦PHONE:test-value⟧");
        var mask = new Corpus.Scores().add(row, List.of(), false);
        var missing = new TurnIdentifiers();
        assertThatThrownBy(() -> missing.add(row, List.of("a"), mask, false))
                .isInstanceOf(AssertionError.class).hasMessageContaining("integrity:1").hasMessageNotContaining("test-value");
        assertThatThrownBy(() -> new TurnIdentifiers(TurnIdentifiers.id("PHONE", 1), TurnIdentifiers.id("PHONE", 1)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("duplicate annotation");
        var unused = new TurnIdentifiers(TurnIdentifiers.id("PHONE", 1));
        assertThatThrownBy(() -> new TurnIdentifiers().include(unused))
                .isInstanceOf(AssertionError.class).hasMessageContaining("unused annotations");
        var correction = new TurnIdentifiers(TurnIdentifiers.replacement("PHONE", 1));
        assertThatThrownBy(() -> correction.add(row, List.of("a"), mask, false))
                .isInstanceOf(AssertionError.class).hasMessageContaining("correction in integrity:1");
    }

    @Test
    void localRulesWithAndWithoutBindings() throws IOException {
        for (var language : List.of("pt", "en")) {
            evaluate(language, DetectionProfile.PERFORMANCE, null, false);
            evaluate(language, DetectionProfile.PERFORMANCE, null, true);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void portugueseWithAndWithoutBindings() throws IOException {
        try (var model = new PtBrDetector(Path.of(System.getProperty("incognito.ptbr.directory")))) {
            evaluateProfiles("pt", model);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.en.directory", matches = ".+")
    void englishWithAndWithoutBindings() throws IOException {
        try (var model = new EnglishDetector(Path.of(System.getProperty("incognito.en.directory")))) {
            evaluateProfiles("en", model);
        }
    }

    private static void evaluateProfiles(String language, Detector model) throws IOException {
        for (var profile : List.of(DetectionProfile.BALANCED, DetectionProfile.STRICT)) {
            evaluate(language, profile, model, false);
            evaluate(language, profile, model, true);
        }
    }

    private static void evaluate(String language, DetectionProfile profile, Detector model, boolean trusted)
            throws IOException {
        var detector = profile.detector(model);
        var scores = new Corpus.Scores();
        var people = new People(0, 0, 0, 0, 0);
        var identifiers = new TurnIdentifiers();
        try (var paths = Files.list(Path.of("src/test/resources/turns", language))) {
            var files = paths.filter(path -> path.toString().endsWith(".txt")).sorted().toList();
            assertThat(files).hasSize(5);
            for (var file : files) {
                try (var chat = new Conversation()) {
                    var thread = TurnIdentifiers.forFile(file);
                    people = people.plus(replay(file, chat, detector, trusted, scores, 10, 2, thread));
                    identifiers.include(thread);
                    assertThat(chat.snapshot().mentions()).hasSize(trusted ? 1 : 0);
                }
            }
        }
        System.out.printf("turns %s %s trusted=%s %s peopleFullyCovered=%d/%d knownMentions=%d/%d ambiguousNames=%d %s%n",
                language, profile, trusted, scores, people.complete(), people.total(), people.coveredMentions(),
                people.mentions(), people.ambiguous(), identifiers);
        boolean pt = language.equals("pt");
        int ids = pt ? 21 : 22;
        int mentions = pt ? 33 : 36;
        assertThat(identifiers.all()).isEqualTo(new TurnIdentifiers.Coverage(ids, ids, mentions, mentions));
        assertThat(identifiers.repeated().total()).isEqualTo(pt ? 12 : 14);
        assertThat(identifiers.repeatedContacts().total()).isEqualTo(pt ? 6 : 7);
        assertThat(identifiers.previousNumbers()).isEqualTo(new TurnIdentifiers.Coverage(5, 5, 10, 10));
        assertThat(identifiers.replacementNumbers()).isEqualTo(new TurnIdentifiers.Coverage(5, 5, 7, 7));
        assertThat(identifiers.committed + identifiers.refused).isEqualTo(40);
        assertThat(identifiers.incompleteCommitted + identifiers.refused).isEqualTo(scores.leakedExamples);
        scores.byType.forEach((type, spans) -> {
            if (!type.equals("PERSON")) {
                assertThat(spans.exact).as("%s exact", type).isEqualTo(spans.expected);
            }
        });
        assertThat(people.total()).isEqualTo(10);
        assertThat(people.mentions()).isEqualTo(language.equals("pt") ? 20 : 14);
        assertThat(people.ambiguous()).isEqualTo(5);
        if (trusted || profile != DetectionProfile.PERFORMANCE) {
            assertThat(people.complete()).isEqualTo(people.total());
        }
        else {
            assertThat(people.coveredMentions()).isGreaterThanOrEqualTo(language.equals("pt") ? 5 : 1);
            if (language.equals("pt")) {
                assertThat(people.complete()).isGreaterThanOrEqualTo(2);
            }
        }
        assertThat(scores.controls).isEqualTo(10);
        assertThat(scores.expected).isEqualTo(language.equals("pt") ? 58 : 55);
        int minimum = language.equals("pt") ? 39 : 37;
        assertThat(scores.exact).isGreaterThanOrEqualTo(profile == DetectionProfile.PERFORMANCE && !trusted
                ? minimum : scores.expected);
        assertThat(scores.predicted).isEqualTo(scores.exact);
    }

    record People(int complete, int total, int coveredMentions, int mentions, int ambiguous) {
        People plus(People other) {
            return new People(complete + other.complete, total + other.total, coveredMentions + other.coveredMentions,
                    mentions + other.mentions, ambiguous + other.ambiguous);
        }
    }

    // An owner label is meaningful only inside this conversation.
    private static final class ThreadPeople {
        final Map<String, Boolean> covered = new HashMap<>();
        int mentions;
        int coveredMentions;
        int ambiguous;

        void add(Corpus.Example row, List<String> owners, Corpus.Mask mask) {
            for (int i = 0; i < owners.size(); i++) {
                var hit = row.expected().get(i);
                if (!hit.type().equals("PERSON")) {
                    continue;
                }
                String owner = owners.get(i);
                if (owner.equals("?")) {
                    ambiguous++;
                    continue;
                }
                assertThat(owner).as("person owner %s", row).isIn("a", "b");
                boolean masked = mask.fullyCovered().contains(hit);
                covered.merge(owner, masked, Boolean::logicalAnd);
                mentions++;
                if (masked) {
                    coveredMentions++;
                }
            }
        }

        People result() {
            int complete = (int) covered.values().stream().filter(Boolean::booleanValue).count();
            return new People(complete, covered.size(), coveredMentions, mentions, ambiguous);
        }
    }

    static People replay(Path file, Conversation chat, Detector detector, boolean trusted, Corpus.Scores scores,
            int turns, int expectedControls) throws IOException {
        return replay(file, chat, detector, trusted, scores, turns, expectedControls, null);
    }

    private static People replay(Path file, Conversation chat, Detector detector, boolean trusted, Corpus.Scores scores,
            int turns, int expectedControls, TurnIdentifiers identifiers) throws IOException {
        var lines = Files.readAllLines(file);
        assertThat(lines.size()).as("turns in %s", file).isEqualTo(turns);
        var active = new HashMap<Field, String>();
        var mentions = new HashMap<String, Scope.Mention>();
        int controls = 0;
        var people = new ThreadPeople();
        for (int i = 0; i < lines.size(); i++) {
            var tags = OWNER.matcher(lines.get(i));
            var owners = tags.results().map(match -> match.group(2)).toList();
            var row = Corpus.parse(file.getFileName().toString(), i + 1, tags.replaceAll("⟦$1:"));
            assertThat(owners).hasSize(row.expected().size());
            var bindings = trusted ? bindings(row, owners, active) : List.<IdentityBinding>of();
            try (var turn = chat.begin()) {
                if (owners.isEmpty()) {
                    controls++;
                    var previous = chat.snapshot();
                    assertThatThrownBy(() -> turn.protect(row.text(), detector, bindings))
                            .as("control %s", row).isInstanceOf(Conversation.NoDetectionsException.class);
                    assertThat(chat.snapshot()).isEqualTo(previous);
                    scores.add(row, List.of(), false);
                    continue;
                }
                String output;
                try {
                    output = turn.protect(row.text(), detector, bindings);
                }
                catch (Conversation.NoDetectionsException missed) {
                    assertThat(trusted).as("bound %s", row).isFalse();
                    var mask = scores.add(row, List.of(), false);
                    people.add(row, owners, mask);
                    if (identifiers != null) {
                        identifiers.add(row, owners, mask, false);
                    }
                    continue;
                }
                turn.commit();
                var hits = ConversationEvaluationTests.reconstruct(chat, row, output);
                var mask = scores.add(row, hits, false);
                people.add(row, owners, mask);
                if (identifiers != null) {
                    identifiers.add(row, owners, mask, true);
                }
                if (trusted) {
                    checkReferences(chat, row, owners, output, hits, active, mentions);
                }
                var edges = active.entrySet().stream().map(entry -> new Scope.Edge(
                        chat.personToken(entry.getKey().owner()), "USES", entry.getValue())).toList();
                assertThat(chat.snapshot().edges()).as("owners %s", row).containsExactlyInAnyOrderElementsOf(edges);
                assertThat(chat.snapshot().mentions()).as("pending %s", row).isEqualTo(mentions);
            }
        }
        assertThat(controls).isEqualTo(expectedControls);
        return people.result();
    }

    private static void checkReferences(Conversation chat, Corpus.Example row, List<String> owners, String output,
            List<Detector.Hit> hits, Map<Field, String> active, Map<String, Scope.Mention> mentions) {
        var tokens = ConversationEvaluationTests.TOKEN.matcher(output).results().map(m -> m.group()).toList();
        for (int j = 0; j < row.expected().size(); j++) {
            var hit = row.expected().get(j);
            var tag = owners.get(j);
            int index = hits.indexOf(hit);
            if (index < 0 && tag.equals("?") && hit.type().equals("PERSON")) {
                assertThat(hits).as("covered ambiguous name %s", row)
                        .anyMatch(found -> found.start() <= hit.start() && found.end() >= hit.end());
                continue;
            }
            assertThat(index).as("exact binding %s", row).isNotNegative();
            var token = tokens.get(index);
            if (hit.type().equals("PERSON")) {
                if (tag.equals("?")) {
                    var candidates = Set.of(chat.personToken("a"), chat.personToken("b"));
                    mentions.put(token, new Scope.Mention(candidates, Optional.empty()));
                }
                else {
                    assertThat(token).as("person %s", row).isEqualTo(chat.personToken(tag));
                }
            }
            else {
                var value = row.text().substring(hit.start(), hit.end());
                assertThat(chat.referencesFor(hit.type(), value)).as("reuse %s", row).containsExactly(token);
                for (var id : ids(tag)) {
                    active.put(new Field(id, hit.type()), token);
                }
            }
        }
    }

    private static List<String> ids(String tag) {
        return tag.equals("?") ? List.of() : List.of(tag.replace("!", "").split("\\+"));
    }

    private static List<IdentityBinding> bindings(Corpus.Example row, List<String> owners, Map<Field, String> active) {
        var result = new ArrayList<IdentityBinding>();
        for (int i = 0; i < owners.size(); i++) {
            var hit = row.expected().get(i);
            var tag = owners.get(i);
            for (var id : ids(tag)) {
                if (hit.type().equals("PERSON")) {
                    result.add(IdentityBinding.person(hit.start(), hit.end(), id));
                }
                else if (tag.endsWith("!")) {
                    var previous = active.get(new Field(id, hit.type()));
                    result.add(IdentityBinding.replacing(hit.type(), hit.start(), hit.end(), id, "USES", previous));
                }
                else {
                    result.add(IdentityBinding.attribute(hit.type(), hit.start(), hit.end(), id, "USES"));
                }
            }
        }
        return result;
    }
}

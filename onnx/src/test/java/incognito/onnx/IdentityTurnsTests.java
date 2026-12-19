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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentityTurnsTests {

    static final Pattern OWNER = Pattern.compile("⟦([A-Z_]+)#(a\\+b|[ab]!?|\\?):");

    private record Field(String owner, String type) {}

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
        try (var paths = Files.list(Path.of("src/test/resources/turns", language))) {
            var files = paths.filter(path -> path.toString().endsWith(".txt")).sorted().toList();
            assertThat(files).hasSize(5);
            for (var file : files) {
                try (var chat = new Conversation()) {
                    replay(file, chat, detector, trusted, scores, 10, 2);
                    assertThat(chat.snapshot().mentions()).hasSize(trusted ? 1 : 0);
                }
            }
        }
        System.out.printf("turns %s %s trusted=%s %s%n", language, profile, trusted, scores);
        assertThat(scores.expected).isEqualTo(language.equals("pt") ? 58 : 55);
        int minimum = language.equals("pt") ? 39 : 37;
        assertThat(scores.exact).isGreaterThanOrEqualTo(profile == DetectionProfile.PERFORMANCE && !trusted
                ? minimum : scores.expected);
        assertThat(scores.predicted).isEqualTo(scores.exact);
    }

    static void replay(Path file, Conversation chat, Detector detector, boolean trusted, Corpus.Scores scores,
            int turns, int expectedControls) throws IOException {
        var lines = Files.readAllLines(file);
        assertThat(lines).hasSize(turns);
        var active = new HashMap<Field, String>();
        var mentions = new HashMap<String, Scope.Mention>();
        int controls = 0;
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
                    continue;
                }
                String output;
                try {
                    output = turn.protect(row.text(), detector, bindings);
                }
                catch (Conversation.NoDetectionsException missed) {
                    assertThat(trusted).as("bound %s", row).isFalse();
                    assertThat(row.expected()).allMatch(hit -> hit.type().equals("PERSON"));
                    scores.add(row, List.of(), false);
                    continue;
                }
                turn.commit();
                var hits = ConversationEvaluationTests.reconstruct(chat, row, output);
                scores.add(row, hits, false);
                assertThat(hits).as("attributes %s", row).containsAll(row.expected().stream()
                        .filter(hit -> !hit.type().equals("PERSON")).toList());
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

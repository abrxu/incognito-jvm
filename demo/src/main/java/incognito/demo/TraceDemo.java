package incognito.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import incognito.Conversation;
import incognito.ConversationStore;
import incognito.DetectionProfile;
import incognito.IdentityBinding;
import incognito.onnx.EnglishDetector;
import incognito.Scope;
import incognito.springai.DispatchRejectedException;
import incognito.springai.DispatchReview;
import incognito.springai.IncognitoAdvisor;
import incognito.springai.ProtectedPrompt;
import incognito.springai.ProtectedTools;
import incognito.springai.Sensitive;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class TraceDemo {

    @EnableAutoConfiguration
    static class Consumer {}

    @ProtectedPrompt("Consulte a conta de {name}.")
    public record Account(@Sensitive("PERSON") String name) {}

    @ProtectedPrompt("Conta ativa. Contato: {email}.")
    public record Active(@Sensitive("EMAIL") String email) {}

    record Entity(String token, String value, String type) {}
    record Link(String from, String to, String label) {}
    record Scenario(String mode, String title, String original, String protectedText, List<JsonNode> providerRequests,
            List<String> chunks, String restored, List<Entity> entities, List<Link> edges, long elapsedMs) {}

    record Trace(List<Scenario> scenarios, List<Scenario> conversation) {}

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final Pattern TOKEN = Pattern.compile("<([A-Z_]+):[0-9a-f]{32}>");
    private static final String REGISTER = "Meu nome é João da Silva, meu CPF é 123.456.789-00 e meu e-mail é teste@example.org.";
    private static final String BIRTHDAY = "1982-12-17";
    private static final String SPOKEN_BIRTHDAY = "dezessete do doze de oitenta e dois";
    private static final String PHONE = "(00)90000-0012";
    private static final String EXTRA_FIELD = ",\"observacao\":\"palavra de acesso: vento de inverno\"";
    private static final String CONTACT_FIELDS = Pattern.quote("{\"diaNascimento\":\"") + "<DATE_OF_BIRTH:[0-9a-f]{32}>"
            + Pattern.quote("\",\"fone\":\"") + "<PHONE:[0-9a-f]{32}>" + Pattern.quote("\"");
    private static final String QUERY = "Meu nome é Maria Souza. Consulte a minha conta.";
    private static final String PERSON = "Maria Souza";
    private static final String EMAIL = "maria@example.org";

    public static void main(String[] args) throws IOException {
        if (args.length != 2 && args.length != 3) {
            throw new IllegalArgumentException("Expected model directory and destination HTML file and optional English model directory");
        }
        var trace = run(Path.of(args[0]), args.length == 3 ? Path.of(args[2]) : null);
        writeReplay(trace, Path.of(args[1]));
    }

    static void writeReplay(Trace trace, Path output) throws IOException {
        var json = new ObjectMapper().writeValueAsString(trace).replace("<", "\\u003c");
        try (var stream = TraceDemo.class.getResourceAsStream("/index.html")) {
            var html = new String(stream.readAllBytes(), UTF_8);
            Files.writeString(output, html.replace("__TRACE_JSON__", json), UTF_8);
        }
    }

    private static Trace run(Path directory, Path englishDirectory) throws IOException {
        try (var provider = new LoopbackProvider(); var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("demo", Map.of(
                    "incognito.enabled", true,
                    "incognito.advisor.enabled", true,
                    "incognito.conversation.enabled", true,
                    "incognito.profile", "balanced",
                    "incognito.onnx.enabled", true,
                    "incognito.onnx.directory", directory.toAbsolutePath().toString())));
            context.register(Consumer.class);
            context.registerBean(ChatModel.class, provider::model);
            var rejected = new AtomicReference<String>();
            context.registerBean(DispatchReview.class, () -> candidate -> {
                boolean approved = candidate.matches(
                        "Meu nome é <PERSON:[0-9a-f]{32}>, meu CPF é <CPF:[0-9a-f]{32}> e meu e-mail é <EMAIL:[0-9a-f]{32}>[.]")
                        || candidate.matches("Meu nome é <PERSON:[0-9a-f]{32}>[.] Consulte a minha conta[.]")
                        || candidate.matches("O titular <PERSON:[0-9a-f]{32}> pediu revisão do benefício[.]")
                        || candidate.matches("Na mesma família está <PERSON:[0-9a-f]{32}>[.]")
                        || candidate.matches("O <PERSON:[0-9a-f]{32}> enviou o comprovante ontem[.] Pode verificar[?]")
                        || candidate.matches("Consulte a conta de <PERSON:[0-9a-f]{32}>[.]")
                        || approvesContact(candidate);
                if (!approved) {
                    rejected.set(candidate);
                }
                return approved;
            });
            context.refresh();
            var client = context.getBean(ChatClient.Builder.class).build();
            var scenarios = new ArrayList<>(List.of(advisor(client, provider), advisorTool(client, provider),
                    tool(context.getBean(ProtectedTools.class), provider), graph(), birthday(client, provider),
                    blocked(client, provider, rejected), spanish(provider)));
            if (englishDirectory != null) {
                scenarios.add(english(englishDirectory, provider));
            }
            return new Trace(scenarios, conversation(client, context.getBean(ConversationStore.class), provider));
        }
    }

    private static List<Scenario> conversation(ChatClient client, ConversationStore store, LoopbackProvider provider) {
        var original = List.of("O titular João Silva pediu revisão do benefício.", "Na mesma família está João Pereira.",
                "O J O A O enviou o comprovante ontem. Pode verificar?", "Consulte a conta de João Pereira.");
        var titles = List.of("Register the first applicant", "Keep two people named João separate",
                "Keep a spelled-out first name unresolved", "Confirm the right João before a lookup");
        var steps = new ArrayList<Scenario>();
        for (int index = 0; index < original.size(); index++) {
            long start = System.nanoTime();
            var conversation = store.get("demo-principal", "demo-benefit");
            var text = original.get(index);
            var request = client.prompt().user(text);
            switch (index) {
                case 0 -> request.advisors(IncognitoAdvisor.conversation(conversation,
                        person(text, "João Silva", "demo-a")));
                case 1 -> request.advisors(IncognitoAdvisor.withHistory(conversation, 1,
                        person(text, "João Pereira", "demo-b")));
                case 2 -> request.advisors(IncognitoAdvisor.withHistory(conversation, 2));
                case 3 -> {
                    String mention = conversation.snapshot().mentions().keySet().iterator().next();
                    conversation.confirmByApplicationId(mention, "demo-b");
                    request.advisors(IncognitoAdvisor.withConfirmedHistory(conversation, 3,
                            person(text, "João Pereira", "demo-b")))
                            .advisors(IncognitoAdvisor.lookup("status", () -> new Active("pereira@example.org")));
                }
            }
            var chunks = request.stream().content().collectList().block(TIMEOUT);
            var bodies = provider.drain(index == 3 ? 2 : 1);
            var entities = entities(conversation);
            if (index == 3) {
                var result = bodies.getLast().at("/messages/5/content").asText();
                var email = TOKEN.matcher(result).results().findFirst().orElseThrow().group();
                entities.add(new Entity(email, "pereira@example.org", "EMAIL"));
            }
            steps.add(new Scenario("Conversation", titles.get(index), text, conversation.history().getLast(),
                    bodies, chunks, "", entities, links(conversation.snapshot()), elapsed(start)));
        }
        store.remove("demo-principal", "demo-benefit");
        return steps;
    }

    private static IdentityBinding person(String text, String name, String id) {
        int start = text.indexOf(name);
        return IdentityBinding.person(start, start + name.length(), id);
    }

    private static List<Entity> entities(Conversation conversation) {
        var entities = new ArrayList<Entity>();
        for (var name : List.of("João Silva", "João Pereira", "J O A O")) {
            for (var token : conversation.referencesFor("PERSON", name)) {
                entities.add(new Entity(token, name, "PERSON"));
            }
        }
        return entities;
    }

    private static Scenario advisor(ChatClient client, LoopbackProvider provider) {
        return reviewedStream(client, provider, "Advisor", "Protect a registration message", REGISTER,
                Map.of("PERSON", "João da Silva", "CPF", "123.456.789-00", "EMAIL", "teste@example.org"));
    }

    static boolean approvesContact(String candidate) {
        return candidate.matches(CONTACT_FIELDS + Pattern.quote("}"));
    }

    private static String birthdayInput(String date, String extraField) {
        return "{\"diaNascimento\":\"" + date + "\",\"fone\":\"" + PHONE + "\"" + extraField + "}";
    }

    private static Map<String, String> contactValues(String date) {
        return Map.of("DATE_OF_BIRTH", date, "PHONE", PHONE);
    }

    private static Scenario birthday(ChatClient client, LoopbackProvider provider) {
        return reviewedStream(client, provider, "JSON", "Protect a birth date and phone number in JSON",
                birthdayInput(BIRTHDAY, ""), contactValues(BIRTHDAY));
    }

    private static Scenario reviewedStream(ChatClient client, LoopbackProvider provider, String mode, String title,
            String input, Map<String, String> values) {
        long start = System.nanoTime();
        var chunks = client.prompt().user(input).stream().content().collectList().block(TIMEOUT);
        var requests = provider.drain(1);
        var text = requests.getFirst().at("/messages/0/content").asText();
        return new Scenario(mode, title, input, text, requests, chunks, "", entities(text, values), List.of(), elapsed(start));
    }

    private static List<Entity> entities(String text, Map<String, String> values) {
        return TOKEN.matcher(text).results().map(m -> new Entity(m.group(), values.get(m.group(1)), m.group(1))).toList();
    }

    static boolean approvesSpanish(String candidate) {
        return candidate.matches("Me llamo <PERSON:[0-9a-f]{32}>[.] DNI: <DOCUMENT:[0-9a-f]{32}>[.] "
                + "Correo: <EMAIL:[0-9a-f]{32}>[.]");
    }

    static Scenario spanish(LoopbackProvider provider) {
        // Keep the Spanish opt-in and its review policy separate from the PT-BR model.
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("spanish-demo", Map.of(
                    "incognito.enabled", true,
                    "incognito.advisor.enabled", true,
                    "incognito.profile", "performance",
                    "incognito.spanish.enabled", true,
                    "incognito.onnx.enabled", false)));
            context.register(Consumer.class);
            context.registerBean(ChatModel.class, provider::model);
            context.registerBean(DispatchReview.class, () -> TraceDemo::approvesSpanish);
            context.refresh();
            var client = context.getBean(ChatClient.Builder.class).build();
            return reviewedStream(client, provider, "Spanish", "Protect a Spanish name, DNI and email",
                    "Me llamo Luz Niebla. DNI: 00000000Z. Correo: desk@example.org.",
                    Map.of("PERSON", "Luz Niebla", "DOCUMENT", "00000000Z", "EMAIL", "desk@example.org"));
        }
    }

    private static Scenario english(Path directory, LoopbackProvider provider) {
        String name = "J O H N";
        String address = "74 Rose Street, Boston, MA 02110";
        String input = "Please contact " + name + " at " + address + ".";
        try (var local = new EnglishDetector(directory)) {
            var detector = DetectionProfile.BALANCED.detector(local);
            var client = IncognitoAdvisor.builder(provider.model(), detector,
                    candidate -> candidate.matches("Please contact <PERSON:[0-9a-f]{32}> at <ADDRESS:[0-9a-f]{32}>[.]"))
                    .build();
            return reviewedStream(client, provider, "English", "Protect a spelled-out name and a US address", input,
                    Map.of("PERSON", name, "ADDRESS", address));
        }
    }

    private static Scenario advisorTool(ChatClient client, LoopbackProvider provider) {
        long start = System.nanoTime();
        var chunks = client.prompt().user(QUERY)
                .advisors(IncognitoAdvisor.lookup("status", () -> new Active(EMAIL)))
                .stream().content().collectList().block(TIMEOUT);
        var requests = provider.drain(2);
        var text = requests.getFirst().at("/messages/0/content").asText();
        var result = requests.getLast().at("/messages/2/content").asText();
        var name = TOKEN.matcher(text).results().findFirst().orElseThrow().group();
        var email = TOKEN.matcher(result).results().findFirst().orElseThrow().group();
        return new Scenario("Advisor + tool", "Check a status from a free-text request", QUERY, text,
                requests, chunks, "", List.of(new Entity(name, PERSON, "PERSON"), new Entity(email, EMAIL, "EMAIL")),
                List.of(), elapsed(start));
    }

    private static Scenario tool(ProtectedTools tools, LoopbackProvider provider) {
        long start = System.nanoTime();
        try (var scope = new Scope()) {
            var chunks = tools.stream(scope, new Account(PERSON), "status", () -> new Active(EMAIL))
                    .mapNotNull(chunk -> chunk.getResult().getOutput().getText()).collectList().block(TIMEOUT);
            var requests = provider.drain(2);
            var permitted = scope.referencesFor("PERSON", PERSON);
            var name = permitted.iterator().next();
            var email = scope.referencesFor("EMAIL", EMAIL).iterator().next();
            var restored = scope.restore(String.join("", chunks), permitted);
            scope.link(name, "CONTACT", email);
            return new Scenario("Record + tool", "Restore an authorized name after streaming", "Consulte a conta de " + PERSON + ".",
                    requests.getFirst().at("/messages/0/content").asText(), requests, chunks, restored,
                    List.of(new Entity(name, PERSON, "PERSON"), new Entity(email, EMAIL, "EMAIL")), links(scope.snapshot()), elapsed(start));
        }
    }

    private static Scenario blocked(ChatClient client, LoopbackProvider provider, AtomicReference<String> rejected) {
        long start = System.nanoTime();
        String input = birthdayInput(SPOKEN_BIRTHDAY, EXTRA_FIELD);
        try {
            client.prompt().user(input).call().content();
            throw new AssertionError("Expected local review to block an unexpected JSON field");
        }
        catch (DispatchRejectedException failure) {
            var preview = rejected.getAndSet(null);
            if (failure.reason() != DispatchRejectedException.Reason.REVIEW_DENIED || preview == null
                    || !preview.matches(CONTACT_FIELDS + Pattern.quote(EXTRA_FIELD + "}"))) {
                throw failure;
            }
            return new Scenario("Blocked", "Reject an unexpected JSON field", input, preview, provider.drain(0),
                    List.of(), "", entities(preview, contactValues(SPOKEN_BIRTHDAY)), List.of(), elapsed(start));
        }
    }

    private static Scenario graph() {
        long start = System.nanoTime();
        try (var scope = new Scope()) {
            String first = scope.issue("PERSON", "João Silva");
            String second = scope.issue("PERSON", "João Pereira");
            String mention = scope.pending("PERSON", "João", Set.of(first, second));
            String doc = scope.issue("DOCUMENT", "12345678");
            scope.link(mention, "PRESENTED", doc);
            scope.registerApplicationId(second, "synthetic-42");
            scope.confirmByApplicationId(mention, "synthetic-42");
            String original = "João Silva e João Pereira. João apresentou 12345678.";
            String text = scope.protect(original, List.of(new Scope.Span(0, 10, first), new Scope.Span(13, 25, second),
                    new Scope.Span(27, 31, mention), new Scope.Span(43, 51, doc)));
            return new Scenario("Local graph", "Resolve a name with a trusted ID", original, text,
                    List.of(), List.of(), scope.restore(text, Set.of(first, second, mention, doc)),
                    List.of(new Entity(first, "João Silva", "PERSON"), new Entity(second, "João Pereira", "PERSON"),
                            new Entity(mention, "João", "PERSON"), new Entity(doc, "12345678", "DOCUMENT")),
                    links(scope.snapshot()), elapsed(start));
        }
    }

    private static List<Link> links(Scope.Graph graph) {
        var links = new ArrayList<Link>();
        graph.edges().forEach(edge -> links.add(new Link(edge.source(), edge.target(), edge.relation())));
        graph.mentions().forEach((token, mention) -> mention.resolved().ifPresentOrElse(
                target -> links.add(new Link(token, target, "RESOLVED TO")),
                () -> mention.candidates().forEach(target -> links.add(new Link(token, target, "POSSIBLE")))));
        return links;
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}

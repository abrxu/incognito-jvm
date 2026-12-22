package incognito.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class TraceDemoTests {

    @Test
    void reviewRequiresExactlyTwoFullyProtectedContactFields() {
        String date = "<DATE_OF_BIRTH:" + "a".repeat(32) + ">";
        String phone = "<PHONE:" + "b".repeat(32) + ">";
        String fields = "{\"diaNascimento\":\"" + date + "\",\"fone\":\"" + phone + "\"";
        assertThat(TraceDemo.approvesContact(fields + "}")).isTrue();
        assertThat(TraceDemo.approvesContact(fields.replace("PHONE", "SENSITIVE") + "}")).isFalse();
        assertThat(TraceDemo.approvesContact(fields.replace("PHONE", "CPF") + "}")).isFalse();
        assertThat(TraceDemo.approvesContact(fields + ",\"observacao\":\"" + phone + "\"}")).isFalse();
        assertThat(TraceDemo.approvesContact(fields.replace(date, date + " e dois") + "}")).isFalse();
        assertThat(TraceDemo.approvesContact(fields.replace(phone, phone + "0012") + "}")).isFalse();
    }

    @Test
    void spanishReplayUsesTheGuardedBootClientWithoutModels() throws Exception {
        var output = Path.of("target", "incognito-es.html");
        try (var provider = new LoopbackProvider()) {
            var spanish = TraceDemo.spanish(provider);
            TraceDemo.writeReplay(new TraceDemo.Trace(List.of(spanish), List.of()), output);
        }
        var trace = readTrace(Files.readString(output));
        assertThat(trace.path("conversation").size()).isZero();
        assertThat(trace.path("scenarios").size()).isOne();
        var spanish = trace.at("/scenarios/0");
        verifySpanish(spanish);
        String reviewed = spanish.path("protectedText").asText();
        assertThat(TraceDemo.approvesSpanish(reviewed)).isTrue();
        assertThat(TraceDemo.approvesSpanish(reviewed.replace("DOCUMENT", "SENSITIVE"))).isFalse();
        assertThat(TraceDemo.approvesSpanish(reviewed.replace(". Correo", "Z. Correo"))).isFalse();
        assertThat(TraceDemo.approvesSpanish(reviewed + " Extra.")).isFalse();
    }

    private static void verifySpanish(JsonNode scenario) {
        assertThat(scenario.path("mode").asText()).isEqualTo("Spanish");
        assertThat(scenario.path("original").asText())
                .isEqualTo("Me llamo Luz Niebla. DNI: 00000000Z. Correo: desk@example.org.");
        var requests = scenario.path("providerRequests");
        assertThat(requests.size()).isOne();
        assertThat(requests.at("/0/stream").asBoolean()).isTrue();
        assertThat(requests.at("/0/messages").size()).isOne();
        assertThat(requests.at("/0/messages/0/role").asText()).isEqualTo("user");
        assertThat(requests.toString()).doesNotContain("Luz", "Niebla", "00000000Z", "desk", "example.org");
        var entities = scenario.path("entities");
        assertThat(entities.size()).isEqualTo(3);
        var types = List.of("PERSON", "DOCUMENT", "EMAIL");
        var values = List.of("Luz Niebla", "00000000Z", "desk@example.org");
        for (int i = 0; i < types.size(); i++) {
            var entity = entities.get(i);
            assertThat(entity.path("type").asText()).isEqualTo(types.get(i));
            assertThat(entity.path("token").asText()).matches("<" + types.get(i) + ":[a-f0-9]{32}>");
            assertThat(entity.path("value").asText()).isEqualTo(values.get(i));
        }
        String person = entities.at("/0/token").asText();
        String sent = requests.at("/0/messages/0/content").asText();
        assertThat(sent).isEqualTo("Me llamo " + person + ". DNI: " + entities.at("/1/token").asText()
                + ". Correo: " + entities.at("/2/token").asText() + ".");
        assertThat(scenario.path("protectedText").asText()).isEqualTo(sent);
        var reply = new StringBuilder();
        assertThat(scenario.path("chunks").size()).isGreaterThan(1);
        scenario.path("chunks").forEach(chunk -> {
            assertThat(chunk.asText()).doesNotContain(person);
            reply.append(chunk.asText());
        });
        assertThat(reply.toString()).isEqualTo("Registro de " + person + " recibido.");
        assertThat(scenario.path("restored").asText()).isEmpty();
    }

    private static JsonNode readTrace(String html) throws Exception {
        var trace = Pattern.compile("const trace = (.*?);</script>").matcher(html);
        assertThat(trace.find()).isTrue();
        return new ObjectMapper().readTree(trace.group(1));
    }

    @Test
    @EnabledIfSystemProperty(named = "incognito.ptbr.directory", matches = ".+")
    void producesLocalReplayThroughTheBootConsumer() throws Exception {
        var output = Path.of("target", "incognito-jvm.html").toAbsolutePath();
        String portuguese = System.getProperty("incognito.ptbr.directory");
        String english = System.getProperty("incognito.en.directory", "");
        TraceDemo.main(english.isBlank() ? new String[] {portuguese, output.toString()}
                : new String[] {portuguese, output.toString(), english});
        var html = Files.readString(output);
        assertThat(html).doesNotContain("__TRACE_JSON__").contains("A conta de Maria Souza está ativa.", "RESOLVED TO");
        var data = readTrace(html);
        verifyConversation(data.path("conversation"));
        var scenarios = data.path("scenarios");
        assertThat(scenarios.size()).isEqualTo(english.isBlank() ? 7 : 8);
        verifySpanish(scenarios.get(6));
        if (!english.isBlank()) {
            assertThat(scenarios.at("/7/protectedText").asText())
                    .matches("Please contact <PERSON:[a-f0-9]{32}> at <ADDRESS:[a-f0-9]{32}>[.]");
            assertThat(scenarios.at("/7/providerRequests").toString()).doesNotContain("J O H N", "Rose", "Boston", "02110");
        }
        verifyBirthDates(scenarios.get(4), scenarios.get(5));
        for (int i = 0; i < scenarios.size(); i++) {
            var scenario = scenarios.get(i);
            var requests = scenario.path("providerRequests");
            assertThat(requests.size()).isEqualTo(switch (i) {
                case 0, 4, 6, 7 -> 1;
                case 1, 2 -> 2;
                default -> 0;
            });
            assertThat(requests.toString()).doesNotContain("João", "Maria", "Silva", "Souza", "123.456",
                    "example.org", "12345678", "synthetic-42", "incognito.springai");
            verifyNoContactDetails(requests);
            for (var request : requests) {
                assertThat(request.path("stream").asBoolean()).isTrue();
                assertThat(request.at("/messages/0/content")).isEqualTo(scenario.get("protectedText"));
            }
            if (requests.size() == 2) {
                assertThat(requests.at("/0/tools/0/function/name").asText()).isEqualTo("status");
                assertThat(requests.get(1).has("tools")).isFalse();
                assertThat(requests.at("/1/messages/1/tool_calls/0/function/arguments").asText()).isEqualTo("{}");
                assertThat(requests.at("/1/messages/2/content").asText()).matches("Conta ativa. Contato: <EMAIL:[a-f0-9]{32}>[.]");
                assertThat(scenario.path("chunks").size()).isGreaterThan(1);
            }
        }
    }

    private static void verifyBirthDates(JsonNode numeric, JsonNode spoken) throws Exception {
        var mapper = new ObjectMapper();
        var original = mapper.readTree(numeric.path("original").asText());
        assertThat(original.path("diaNascimento").asText()).isEqualTo("1982-12-17");
        assertThat(original.path("fone").asText()).isEqualTo("(00)90000-0012");
        var sent = mapper.readTree(numeric.at("/providerRequests/0/messages/0/content").asText());
        assertThat(sent.size()).isEqualTo(2);
        assertThat(sent.path("diaNascimento").asText()).matches("<DATE_OF_BIRTH:[a-f0-9]{32}>");
        assertThat(sent.path("fone").asText()).matches("<PHONE:[a-f0-9]{32}>");
        assertThat(numeric.at("/entities/0/token")).isEqualTo(sent.path("diaNascimento"));
        assertThat(numeric.at("/entities/0/value")).isEqualTo(original.path("diaNascimento"));
        assertThat(numeric.at("/entities/1/token")).isEqualTo(sent.path("fone"));
        assertThat(numeric.at("/entities/1/value")).isEqualTo(original.path("fone"));
        assertThat(numeric.path("chunks").size()).isGreaterThan(1);
        var dictated = mapper.readTree(spoken.path("original").asText());
        assertThat(dictated.size()).isEqualTo(3);
        assertThat(dictated.path("diaNascimento").asText()).isEqualTo("dezessete do doze de oitenta e dois");
        assertThat(dictated.path("fone")).isEqualTo(original.path("fone"));
        assertThat(dictated.path("observacao").asText()).isEqualTo("palavra de acesso: vento de inverno");
        var rejected = mapper.readTree(spoken.path("protectedText").asText());
        assertThat(rejected.size()).isEqualTo(3);
        assertThat(rejected.path("diaNascimento").asText()).matches("<DATE_OF_BIRTH:[a-f0-9]{32}>");
        assertThat(rejected.path("fone").asText()).matches("<PHONE:[a-f0-9]{32}>");
        assertThat(rejected.path("observacao")).isEqualTo(dictated.path("observacao"));
        assertThat(spoken.path("entities").size()).isEqualTo(2);
        assertThat(spoken.at("/entities/0/token")).isEqualTo(rejected.path("diaNascimento"));
        assertThat(spoken.at("/entities/0/value")).isEqualTo(dictated.path("diaNascimento"));
        assertThat(spoken.at("/entities/1/token")).isEqualTo(rejected.path("fone"));
        assertThat(spoken.at("/entities/1/value")).isEqualTo(dictated.path("fone"));
        assertThat(spoken.path("providerRequests").size()).isZero();
        assertThat(spoken.path("chunks").size()).isZero();
    }

    private static void verifyNoContactDetails(JsonNode requests) {
        assertThat(requests.toString()).doesNotContain("1982-12-17", "dezessete", "oitenta", "90000-0012",
                "observacao", "palavra de acesso", "vento de inverno");
    }

    private static void verifyConversation(JsonNode turns) {
        assertThat(turns.size()).isEqualTo(4);
        var first = turns.at("/0/entities/0/token").asText();
        var second = turns.at("/1/entities/1/token").asText();
        var pending = turns.at("/2/entities/2/token").asText();
        assertThat(java.util.List.of(first, second, pending)).doesNotHaveDuplicates()
                .allMatch(text -> text.matches("<PERSON:[0-9a-f]{32}>"));
        assertThat(turns.at("/2/entities/2/value").asText()).isEqualTo("J O A O");
        assertThat(turns.at("/2/edges").size()).isEqualTo(2);
        for (var candidate : turns.at("/2/edges")) {
            assertThat(candidate.path("label").asText()).isEqualTo("POSSIBLE");
            assertThat(candidate.path("from").asText()).isEqualTo(pending);
            assertThat(candidate.path("to").asText()).isIn(first, second);
        }
        assertThat(turns.at("/3/edges/0/label").asText()).isEqualTo("RESOLVED TO");
        assertThat(turns.at("/3/edges/0/to").asText()).isEqualTo(second);
        for (int i = 0; i < turns.size(); i++) {
            var requests = turns.get(i).path("providerRequests");
            assertThat(requests.size()).isEqualTo(i == 3 ? 2 : 1);
            assertThat(requests.toString()).doesNotContain("João", "J O A O", "Silva", "Pereira", "example.org", "demo-",
                    "POSSIBLE", "RESOLVED", "Qual dos dois", "incognito.springai");
            verifyNoContactDetails(requests);
            assertThat(requests.at("/0/messages").size()).isEqualTo(i + 1);
            for (var request : requests) {
                assertThat(request.path("stream").asBoolean()).isTrue();
                var messages = request.path("messages");
                for (int j = 0; j <= i; j++) {
                    var expected = turns.get(j).path("protectedText").asText();
                    if (i == 3 && j == 2) {
                        expected = expected.replace(pending, second);
                    }
                    assertThat(messages.get(j).path("role").asText()).isEqualTo("user");
                    assertThat(messages.get(j).path("content").asText()).isEqualTo(expected);
                }
            }
        }
        assertThat(turns.at("/2/protectedText").asText()).contains(pending);
        assertThat(turns.at("/3/protectedText").asText()).contains(second);
        var finalRequests = turns.at("/3/providerRequests");
        assertThat(finalRequests.toString()).doesNotContain(pending);
        assertThat(finalRequests.at("/0/tools/0/function/name").asText()).isEqualTo("status");
        assertThat(finalRequests.get(1).has("tools")).isFalse();
        assertThat(finalRequests.at("/1/messages/4/tool_calls/0/function/arguments").asText()).isEqualTo("{}");
        assertThat(finalRequests.at("/1/messages/5/content").asText()).matches("Conta ativa. Contato: <EMAIL:[a-f0-9]{32}>[.]");
        assertThat(turns.at("/3/chunks").toString()).doesNotContain(pending, first);
    }
}

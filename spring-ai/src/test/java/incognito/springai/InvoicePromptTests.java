package incognito.springai;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import incognito.Scope;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;

public class InvoicePromptTests {

    @ProtectedPrompt("Draft an invoice reminder for {contact} ({email}) at {company}, CNPJ {taxId}, contract {contract}.")
    public record BillingRequest(
            @Sensitive("PERSON") String contact,
            @Sensitive("EMAIL") String email,
            @Sensitive("ORGANIZATION") String company,
            @Sensitive("CNPJ") String taxId,
            @Sensitive("DOCUMENT") String contract) {}

    @Test
    void retainsTheSameClassificationOnRecordComponentsAndBackingFields() throws NoSuchFieldException {
        var components = BillingRequest.class.getRecordComponents();
        assertThat(components).extracting(component -> component.getAnnotation(Sensitive.class).value())
                .containsExactly("PERSON", "EMAIL", "ORGANIZATION", "CNPJ", "DOCUMENT");
        for (var component : components) {
            var field = BillingRequest.class.getDeclaredField(component.getName());
            assertThat(field.getAnnotation(Sensitive.class)).isEqualTo(component.getAnnotation(Sensitive.class));
        }
    }

    @Test
    void sendsOnlyFiveTypedTokensToTheModel() {
        var calls = new ArrayList<Prompt>();
        ChatModel model = prompt -> {
            calls.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage("Reminder drafted."))));
        };
        var request = new BillingRequest(
                "Ana Solmar", "ana@example.org", "Oficina Aurora", "00.000.000/0000-47", "CT-48217");

        try (var scope = new Scope()) {
            var response = new ProtectedChat(model).call(scope, request);

            assertThat(response.getResult().getOutput().getText()).isEqualTo("Reminder drafted.");
            assertThat(calls).hasSize(1);
            var prompt = calls.getFirst();
            assertThat(prompt.getInstructions()).singleElement().isInstanceOf(UserMessage.class);
            assertThat(prompt.getContents())
                    .matches("Draft an invoice reminder for <PERSON:[0-9a-f]{32}> [(]<EMAIL:[0-9a-f]{32}>[)]"
                            + " at <ORGANIZATION:[0-9a-f]{32}>, CNPJ <CNPJ:[0-9a-f]{32}>,"
                            + " contract <DOCUMENT:[0-9a-f]{32}>[.]")
                    .doesNotContain(request.contact(), request.email(), request.company(), request.taxId(),
                            request.contract());
            var ids = Pattern.compile("<[A-Z]+:([0-9a-f]{32})>").matcher(prompt.getContents()).results()
                    .map(match -> match.group(1)).toList();
            assertThat(ids).hasSize(5).doesNotHaveDuplicates();
        }
    }
}

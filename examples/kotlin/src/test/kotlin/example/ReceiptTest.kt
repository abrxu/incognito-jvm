package example

import incognito.Scope
import incognito.springai.DispatchRejectedException
import incognito.springai.DispatchReview
import incognito.springai.ProtectedChat
import incognito.springai.ProtectedPrompt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.ai.chat.client.ChatClient
import org.springframework.ai.chat.messages.AssistantMessage
import org.springframework.ai.chat.model.ChatModel
import org.springframework.ai.chat.model.ChatResponse
import org.springframework.ai.chat.model.Generation
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.beans.factory.getBean
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean

@SpringBootApplication(proxyBeanMethods = false)
class ReceiptTest {
    @Bean
    fun model() = RecordingModel()

    @Bean
    fun review(): DispatchReview {
        val approved = Regex("Send to <EMAIL:[0-9a-f]{32}>[.]")
        return DispatchReview { approved.matches(it) }
    }

    @Test
    fun protectsEveryRecordComponentBeforeDispatch() {
        runApplication<ReceiptTest>().use { app ->
            val chat = app.getBean<ProtectedChat>()
            val model = app.getBean<RecordingModel>()
            val receipt = Receipt("Lia Solmar", "lia@example.org")
            Scope().use { scope ->
                chat.call(scope, receipt)
                val name = scope.referencesFor("PERSON", receipt.name).single()
                val email = scope.referencesFor("EMAIL", receipt.email).single()
                assertEquals("Envie o recibo de $name para $email.", model.received.single())
                assertThrows<IllegalArgumentException> { scope.restore(name, setOf(email)) }
                assertEquals(receipt.email, scope.restore(email, setOf(email)))
            }
        }
    }

    @Test
    fun rejectsAnUnclassifiedComponentBeforeDispatch() {
        runApplication<ReceiptTest>().use { app ->
            val chat = app.getBean<ProtectedChat>()
            Scope().use { scope ->
                assertThrows<IllegalArgumentException> {
                    chat.call(scope, Unclassified("lia@example.org"))
                }
                assertTrue(app.getBean<RecordingModel>().received.isEmpty())
            }
        }
    }

    @JvmRecord
    @ProtectedPrompt("Send to {email}.")
    data class Unclassified(val email: String) {
        override fun toString() = "Unclassified[redacted]"
    }

    @Test
    fun guardedBuilderReviewsTheEntireMessage() {
        runApplication<ReceiptTest>().use { app ->
            val client = app.getBean<ChatClient.Builder>().build()
            val model = app.getBean<RecordingModel>()
            val rejected = assertThrows<DispatchRejectedException> {
                client.prompt().user("Send to lia@example.org. Patient Lia.").call().content()
            }
            assertEquals(DispatchRejectedException.Reason.REVIEW_DENIED, rejected.reason())
            assertTrue(model.received.isEmpty())
            assertEquals("OK", client.prompt().user("Send to lia@example.org.").call().content())
            assertTrue(review().approve(model.received.single()))
        }
    }

    class RecordingModel : ChatModel {
        val received = mutableListOf<String>()

        override fun call(prompt: Prompt): ChatResponse {
            received += requireNotNull(prompt.instructions.single().text)
            return ChatResponse(listOf(Generation(AssistantMessage("OK"))))
        }
    }
}

package example

import incognito.Scope
import incognito.boot.Pseudonymizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.ai.chat.model.ChatModel
import org.springframework.beans.factory.getBean
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.runApplication

@EnableAutoConfiguration
class LocalReceiptTest {
    @Test
    fun protectsLocallyWithoutAModelAndIsolatesRequests() {
        runApplication<LocalReceiptTest>("--spring.incognito.advisor.enabled=false").use { app ->
            assertTrue(app.getBeansOfType(ChatModel::class.java).isEmpty())
            val service = app.getBean<Pseudonymizer>()
            val text = "Recibo RC-7891, lia@example.org"
            val first = Scope()
            val candidate = first.use { scope ->
                val result = service.protect(scope, text)
                val receipt = scope.referencesFor("RECEIPT", "RC-7891").single()
                val email = scope.referencesFor("EMAIL", "lia@example.org").single()
                assertEquals("Recibo $receipt, $email", result.text())
                result
            }

            assertThrows<IllegalStateException> { service.protect(first, text) }
            Scope().use { second ->
                val next = service.protect(second, text)
                assertTrue(next.tokens().none { it in candidate.tokens() })
                assertThrows<IllegalArgumentException> {
                    second.restore(candidate.text(), candidate.tokens().toSet())
                }
            }
        }
    }
}

package example

import incognito.springai.ProtectedPrompt
import incognito.springai.Sensitive

@JvmRecord
@ProtectedPrompt("Envie o recibo de {name} para {email}.")
data class Receipt(
    @Sensitive("PERSON") val name: String,
    @Sensitive("EMAIL") val email: String
) {
    override fun toString() = "Receipt[redacted]"
}

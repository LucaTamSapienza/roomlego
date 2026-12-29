package it.roomlego

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordResetTest {
    @Test
    fun accountStatusDoesNotChangeTheConfirmation() {
        val confirmation = passwordResetMessage(null)
        for (code in listOf("ERROR_USER_NOT_FOUND", "ERROR_USER_DISABLED")) {
            assertEquals(confirmation, passwordResetMessage(code, networkFailure = false))
        }
    }

    @Test
    fun networkAndTemporaryFailuresUseDistinctMessagesWithoutExceptionDetails() {
        val network = "Connessione non disponibile. Riconnettiti a Internet e riprova."
        assertEquals(network, passwordResetMessage("", networkFailure = true))
        assertEquals(network, passwordResetMessage(IOException("dettaglio")))
        val temporary = "Servizio temporaneamente indisponibile. Riprova più tardi."
        assertEquals(temporary, passwordResetMessage("ERROR_INTERNAL_ERROR", networkFailure = false))
        assertEquals(temporary, passwordResetMessage(IllegalStateException("dettaglio")))
    }

    @Test
    fun acceptsEmailWithAliasAndSurroundingSpaces() {
        assertTrue(validResetEmail("  a.b+test@example.org  "))
    }

    @Test
    fun rejectsIncompleteOrMalformedAddresses() {
        for (email in listOf("", "a", "a@", "@example.org", "a@localhost", "a@b..org",
            "a..b@example.org", "a b@example.org", "a@-example.org", "a@@example.org")) {
            assertFalse(email, validResetEmail(email))
        }
    }
}

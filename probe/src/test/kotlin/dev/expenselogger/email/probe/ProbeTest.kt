package dev.expenselogger.email.probe

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class ProbeTest {
    @Test fun anonymizationRemovesNamesAddressesReferencesAndUnicode() {
        val result = anonymize("Dear Synthetic Person, INR 123.45 debited to person@upi ref AB1234 at Café. https://example.test/private")
        listOf("Synthetic", "Person", "person@upi", "AB1234", "Café", "example.test", "123").forEach { assertFalse(result.contains(it)) }
        assertTrue(result.contains("debited"))
    }
    @Test fun invalidArgumentsNeverEchoSecrets() {
        val bytes = ByteArrayOutputStream()
        assertEquals(1, runProbe(arrayOf("password-secret"), err = PrintStream(bytes)))
        assertFalse(bytes.toString().contains("password-secret"))
    }
    @Test fun csvEscapesQuotesAndNeutralizesFormula() {
        assertEquals("\"'=1\"", csvCell("=1"))
        assertEquals("\"a\"\"b\"", csvCell("a\"b"))
    }
    @Test fun errorClassificationReturnsFixedCategoriesWithoutLeakingMessages() {
        val err = classifyError(IllegalStateException("secret-token-value"))
        assertFalse(err.contains("secret-token-value"))
        assertTrue(err.contains("EXPENSE_IMAP_PASSWORD"))
    }
}

package dev.expenselogger.email.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractSmokeTest {
    @Test
    fun gmailDefaultsAreReadOnlyFriendly() {
        val cfg = EmailAccountConfig(
            id = "primary",
            label = "Personal Gmail",
            username = "user@gmail.com",
        )
        assertEquals("imap.gmail.com", cfg.host)
        assertEquals(993, cfg.port)
        assertEquals("INBOX", cfg.folder)
        assertTrue(cfg.useGmailExtensions)
    }
}

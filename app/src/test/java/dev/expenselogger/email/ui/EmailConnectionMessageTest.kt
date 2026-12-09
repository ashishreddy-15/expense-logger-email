package dev.expenselogger.email.ui

import dev.expenselogger.email.core.email.imap.MailboxFailure
import org.junit.Assert.*
import org.junit.Test

class EmailConnectionMessageTest {
    @Test fun authenticationAdviceIsReservedForSignInRejection() {
        assertTrue(EmailSetup.connectionFailure(MailboxFailure.AUTHENTICATION).contains("App Password"))
        MailboxFailure.entries.filter { it != MailboxFailure.AUTHENTICATION }.forEach {
            assertFalse(EmailSetup.connectionFailure(it).contains("password", ignoreCase = true))
        }
        assertFalse(EmailSetup.connectionFailure(null).contains("password", ignoreCase = true))
    }

    @Test fun missingLabelAndBrokenBuildHaveSpecificRemedies() {
        assertTrue(EmailSetup.connectionFailure(MailboxFailure.FOLDER_NOT_FOUND).contains("INBOX"))
        assertTrue(EmailSetup.connectionFailure(MailboxFailure.PROVIDER_UNAVAILABLE).contains("latest fixed version"))
        assertTrue(EmailSetup.connectionFailure(MailboxFailure.NETWORK).contains("internet"))
        assertTrue(EmailSetup.connectionFailure(MailboxFailure.TLS).contains("secure connection"))
    }
}

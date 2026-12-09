package dev.expenselogger.email.ui

import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.parser.Highlights
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.TransactionParser
import dev.expenselogger.email.data.DiscoveredSenderGroup
import org.junit.Assert.*
import org.junit.Test

class EmailUiTest {
    @Test fun acceptsGmailAppPasswordAndNestedLabel() {
        assertTrue(EmailSetup.valid("person@gmail.com", "abcd efgh ijkl mnop", "Finance/Bank alerts"))
        assertTrue(EmailSetup.valid("person@googlemail.com", "abcdefghijklmnop", "INBOX"))
        assertFalse(EmailSetup.valid("person@gmail.com.example", "abcdefghijklmnop", "INBOX"))
        assertFalse(EmailSetup.valid("person@gmail.com", "ordinary-password", "INBOX"))
        assertFalse(EmailSetup.valid("person@gmail.com", "abcdefghijklmnop", "\r\nINBOX"))
        assertFalse(EmailSetup.valid("person@gmail.com", "abcdefghijklmnop", " "))
    }

    @Test fun looksUpOpaqueMessageIdsWithoutSmsNumberConversion() {
        val s = SampleData.state()
        val row = s.rows.first()
        for (id in listOf("gmail:test:998877", "imap:test:20:30", "import:abcdef")) {
            val email = row.email.copy(id = id)
            val message = messageFor(s.copy(rows = listOf(row.copy(email = email))), id)
            assertNotNull(message)
            assertEquals(email.subject, message!!.subject)
            assertEquals(email.cleanBody, message.body)
        }
        assertNull(messageFor(s, "cash:1"))
    }

    @Test fun highlightsValuesParsedFromSubjectAndBodyTogether() {
        val subject = "Rs.500 debited from A/c XX1234"
        val body = "Paid to SAMPLE STORE. Ref 123456789012."
        val txn = TransactionParser.parseContent("$subject\n$body") as ParseResult.Transaction
        val message = OriginalEmail("alerts@example.test", 0L, body, txn, subject)
        val text = emailPreviewText(message)
        assertTrue(text.startsWith(subject))
        val highlighted = Highlights.find(text, txn).map { text.substring(it) }
        assertTrue(highlighted.any { it.contains("500") })
        assertTrue(highlighted.any { it.contains("1234") })
    }

    @Test fun bankSelectionCannotEnablePromotionsOrBlanketGoogle() {
        fun group(domain: String, tier: EmailSenderTier, promo: Boolean = false) =
            DiscoveredSenderGroup(domain, "sender@$domain", "Synthetic", tier, promo, 2, 0L)
        assertTrue(EmailSetup.canChooseDomain("hdfcbank.bank.in", null))
        assertTrue(EmailSetup.canChooseDomain("icici.bank.in", group("icici.bank.in", EmailSenderTier.BANK_OR_CARD)))
        assertFalse(EmailSetup.canChooseDomain("offers.sbicard.com", group("offers.sbicard.com", EmailSenderTier.BANK_OR_CARD, true)))
        assertFalse(EmailSetup.canChooseDomain("google.com", group("google.com", EmailSenderTier.UPI_APP)))
        assertFalse(EmailSetup.canChooseDomain("example.test", group("example.test", EmailSenderTier.UNKNOWN)))
    }
}

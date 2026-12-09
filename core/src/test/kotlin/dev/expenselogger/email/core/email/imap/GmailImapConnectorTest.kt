package dev.expenselogger.email.core.email.imap

import org.junit.Assert.*
import org.junit.Test

class GmailImapConnectorTest {
    @Test fun idsAreAccountScopedAndSurviveGmailFolderChanges() {
        assertEquals("gmail:a:99", GmailImapConnector.stableId("a", 1, 2, 99))
        assertEquals("gmail:a:99", GmailImapConnector.stableId("a", 3, 4, 99))
        assertEquals("imap:a:3:4", GmailImapConnector.stableId("a", 3, 4, null))
    }
    @Test fun senderAllowlistRejectsDisplayNameAndSuffixSpoofing() {
        val allowed = setOf("bank.example")
        assertTrue(GmailImapConnector.allowedSender("Bank <alert@bank.example>", allowed))
        assertFalse(GmailImapConnector.allowedSender("alert@bank.example.attacker.test", allowed))
        assertFalse(GmailImapConnector.allowedSender("\"bank.example\" <a@attacker.test>", allowed))
        assertFalse(GmailImapConnector.allowedSender("a@bank.example,b@attacker.test", allowed))
    }
    @Test fun gmailQueryUsesStandardOrParentheses() {
        assertEquals("(from:hdfcbank.net OR from:icicibank.com)", GmailImapConnector.gmailDomainQuery(setOf("icicibank.com", "hdfcbank.net")))
    }
}

package dev.expenselogger.email.core.email.sender

import dev.expenselogger.email.core.contracts.EmailSenderTier
import org.junit.Assert.*
import org.junit.Test

class EmailSenderTest {
    @Test fun verifiedBankDomainsAndLegacySenders() {
        listOf("hdfcbank.bank.in", "hdfc.bank.in", "hdfcbank.net", "hdfcbank.com",
            "icici.bank.in", "customer.icici.bank.in", "custcomm.icici.bank.in", "icicibank.com",
            "sbicard.com", "alerts.sbi.bank.in", "alerts.sbi.co.in", "sbi.co.in").forEach {
            assertEquals(it, EmailSenderTier.BANK_OR_CARD, EmailSender.classify("Alerts <ALERT@$it>").tier)
        }
    }

    @Test fun upiAndInvestmentDomains() {
        listOf("amazonpay.in", "info.paytm.com", "paytm.com", "cred.club", "phonepe.com").forEach {
            assertEquals(it, EmailSenderTier.UPI_APP, EmailSender.classify("alert@$it").tier)
        }
        listOf("groww.in", "reportsmailer.zerodha.net", "mailer.zerodha.com", "zerodha.com",
            "kfintech.com", "camsonline.com", "comm.icicipruamc.com", "update.hdfcsky.com", "update.hdfcsky.in").forEach {
            assertEquals(it, EmailSenderTier.INVESTMENT, EmailSender.classify("alert@$it").tier)
        }
    }

    @Test fun googlePayIsAddressScoped() {
        listOf("googlepay-noreply@google.com", "PAYMENTS-NOREPLY@GOOGLE.COM").forEach {
            assertEquals(EmailSenderTier.UPI_APP, EmailSender.classify(it).tier)
        }
        listOf("other@google.com", "googlepay-noreply@accounts.google.com", "googlepay-noreply@google.com.evil.test",
            "googlepay-noreply+tag@google.com").forEach {
            assertEquals(it, EmailSenderTier.UNKNOWN, EmailSender.classify(it).tier)
        }
    }

    @Test fun denylistWinsAndReceiptDomainsAreDropped() {
        listOf("mailers.hdfcbank.bank.in", "mailers.hdfcbank.net", "offers.sbicard.com",
            "communications.sbi.bank.in", "communications.sbi.co.in", "digest.groww.in",
            "promo.phonepe.com", "newsletter.cred.club", "marketing.paytm.com", "mycardshdfcbank.co",
            "amazon.in", "amazonmusic.com", "receipts.amazon.in", "x.offers.sbicard.com").forEach {
            val sender = EmailSender.classify("alert@$it")
            assertTrue(it, sender.isBulkOrPromo)
            assertEquals(it, EmailSenderTier.UNKNOWN, sender.tier)
        }
    }

    @Test fun bulkHeadersOverrideTrustedSender() {
        assertTrue(EmailSender.classify("alert@icici.bank.in", true).isBulkOrPromo)
        listOf("bulk", " LIST ", "Junk").forEach {
            val sender = EmailSender.classify("alert@sbicard.com", precedence = it)
            assertTrue(sender.isBulkOrPromo)
            assertEquals(EmailSenderTier.UNKNOWN, sender.tier)
        }
        assertFalse(EmailSender.classify("alert@sbicard.com", precedence = "normal").isBulkOrPromo)
    }

    @Test fun spoofedAndAmbiguousHeadersFailClosed() {
        listOf("\"alert@sbicard.com\" <bad@example.test>", "alert@sbicard.com.evil.test",
            "alert@fakehdfcbank.net", "alert@unknown.hdfcbank.net", "alert@sbicard.com, bad@example.test",
            "Group:alert@sbicard.com;", "not an address", "alert@sbicard.com\r\nBcc:bad@example.test").forEach {
            assertEquals(it, EmailSenderTier.UNKNOWN, EmailSender.classify(it).tier)
        }
    }

    @Test fun extractsDecodedNameAddressAndGroupingDomain() {
        val sender = EmailSender.classify("=?UTF-8?B?QmFuayBBbGVydHM=?= <ALERT@CUSTOMER.ICICI.BANK.IN>")
        assertEquals("Bank Alerts", sender.displayName)
        assertEquals("alert@customer.icici.bank.in", sender.address)
        assertEquals("customer.icici.bank.in", sender.domain)
        assertEquals("icici.bank.in", sender.rootDomain)
        assertEquals("sbi.co.in", EmailSender.classify("alert@alerts.sbi.co.in").rootDomain)
    }
}

package dev.expenselogger.email.core.parser

import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.parser.email.EmailTransactionParser
import org.junit.Assert.*
import org.junit.Test

class AccountIdentifierTest {
    @Test fun addressTokensNeverBecomeAccountsRegardlessOfProvider() {
        for (handle in listOf("*******9002@synthetic", "XX9002@another-provider", "***9002@bank.example", "sampleXX9002@any.handle")) {
            assertEquals(listOf("9001"), AccountIdentifiers.find("Paid to $handle. Card (ending 9001)."))
            assertTrue(AccountIdentifiers.find("Account: $handle").isEmpty())
        }
    }

    @Test fun explicitLabelsBeatBareMaskedIdentifiers() {
        assertEquals(listOf("9001", "9002"), AccountIdentifiers.find("XX9002 INR 125 debited from Card (ending 9001)"))
        assertEquals(listOf("9001", "9002"), AccountIdentifiers.find("A/c XX9001 credited to account XX9002"))
    }

    @Test fun maskedFallbackStillWorksWithoutAccountLabels() {
        assertEquals(listOf("9001"), AccountIdentifiers.find("INR 125 debited from XX9001"))
        assertTrue(AccountIdentifiers.find("INR 125 paid to *****9002@synthetic").isEmpty())
    }

    @Test fun emailKeepsCardAndPayeeAsSeparateFieldTypes() {
        val body = """
            INR 125 debited from your RuPay Credit Card (ending 9001)
            Paid to *********9002@synthetic
            Date: 01-01-26
        """.trimIndent()
        val email = NormalizedEmail("gmail:synthetic:1", "synthetic", 1000,
            "alerts@hdfcbank.bank.in", "alerts@hdfcbank.bank.in", "hdfcbank.bank.in", "Transaction alert", body, "")
        for (accounts in listOf(emptySet(), setOf("9001"), setOf("9001", "9002"))) {
            val transaction = EmailTransactionParser.parse(email, ParserConfig(myAccounts = accounts)) as ParseResult.Transaction
            assertEquals("9001", transaction.account)
            assertEquals("*********9002@synthetic", transaction.counterparty)
            assertEquals(TxnKind.DEBIT, transaction.kind) // no false self-transfer from the payee's digits
        }
        assertEquals(ParseResult.Ignored(IgnoreReason.NOT_MY_ACCOUNT),
            EmailTransactionParser.parse(email, ParserConfig(myAccounts = setOf("9002"))))
    }
}

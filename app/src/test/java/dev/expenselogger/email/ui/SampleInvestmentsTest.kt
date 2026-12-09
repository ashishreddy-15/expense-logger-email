package dev.expenselogger.email.ui

import dev.expenselogger.email.data.LedgerRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/** The sample's savings messages parse as investments, so screenshots show the Invested tile and sheet. */
class SampleInvestmentsTest {
    @Test fun sampleHasThreeInvestmentsAndOneWithdrawal() {
        val inv = LedgerRepository.investments(SampleData.state().rows)
        assertEquals(10_000.0, inv.filter { it.outflow }.sumOf { it.amount }, 0.01)
        assertEquals(4_000.0, inv.filter { !it.outflow }.sumOf { it.amount }, 0.01)
    }

    @Test fun savingWithNoPayeeIsLabelledByKind() {
        assertEquals("PPF", LedgerRepository.savingsLabel("INR 2,000.00 debited from A/c XX1234 on 02-DEC-26 for PPF A/c XX4321 contribution"))
        assertEquals("Recurring deposit", LedgerRepository.savingsLabel("Rs.3000 debited towards RD instalment for A/c XX9876"))
        assertEquals(null, LedgerRepository.savingsLabel("Rs.500 debited"))
    }
}

package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import dev.expenselogger.email.core.ledger.Categories
import dev.expenselogger.email.core.ledger.CategorySource
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.ledger.PaymentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PaymentSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private fun samplePayment(
        id: String = "gmail:test:1",
        payee: String? = "SWIGGY",
        categoryId: String? = null,
        categorySource: CategorySource? = null,
    ) = Payment(
        id = id,
        timeMillis = 1_700_000_000_000L,
        amount = 350.0,
        payee = payee,
        account = "1234",
        source = PaymentSource.EMAIL,
        categoryId = categoryId,
        categorySource = categorySource,
        worth = null,
        note = null,
    )

    @Test fun monthlyBillIsVisibleWithoutScrollingAndKeepsItsStateOnReopen() {
        var open by mutableStateOf(true)
        var payment by mutableStateOf(samplePayment())
        rule.setContent { AppTheme {
            if (open) PaymentDetails(payment, UiState(payments = listOf(payment), categories = Categories.DEFAULTS),
                onDismiss = { open = false }, onCategorize = { _, _ -> }, onWorth = {}, onNote = {},
                onDeleteCash = {}, onNotSpending = { _, _ -> },
                onMonthlyBill = { payment = payment.copy(isBill = it) })
        } }
        rule.onNodeWithText("Monthly bill").assertIsDisplayed()
        rule.onNodeWithContentDescription("Monthly bill").assertIsOff().performClick()
        rule.onNodeWithContentDescription("Monthly bill").assertIsOn()
        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Monthly bill").assertIsOn().performClick()
        rule.onNodeWithContentDescription("Monthly bill").assertIsOff()
    }

    @Test fun unnamedPaymentExplainsWhyBillControlIsUnavailable() {
        rule.setContent { AppTheme {
            PaymentSheet(samplePayment(payee = null), Categories.DEFAULTS, {}, { _, _ -> }, {}, {}, {}, onMonthlyBill = {})
        } }
        rule.onNodeWithText("Monthly bill").assertIsDisplayed()
        rule.onNodeWithText("Monthly bills are grouped by payee. This payment has no payee name.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Monthly bill").assertIsNotEnabled()
    }

    @Test fun unnamedPaymentCanBeNamedThenMarkedAsMonthlyBill() {
        var payment by mutableStateOf(samplePayment(payee = null))
        rule.setContent { AppTheme {
            PaymentDetails(payment, UiState(payments = listOf(payment), categories = Categories.DEFAULTS),
                {}, { _, _ -> }, {}, {}, {}, { _, _ -> },
                onMonthlyBill = { payment = payment.copy(isBill = it) },
                onNamePayment = { payment = payment.copy(payee = it) })
        } }
        rule.onRoot().captureRoboImage("build/screenshots/payment-monthly-bill-unknown.png")
        rule.onNodeWithText("Name this payment").performClick()
        rule.onNodeWithText("Payee or bill name").performTextInput("Internet bill")
        rule.onNodeWithText("Save").performClick()
        rule.onNodeWithContentDescription("Monthly bill").performClick().assertIsOn()
        assertEquals("Internet bill", payment.payee)
    }

    @Test
    fun uncheckingAfterCategorizingPersistsAcrossReopen() {
        var open by mutableStateOf(true)
        var payment by mutableStateOf(samplePayment())
        var payeeRules by mutableStateOf(emptyMap<String, String>())
        val key = Ledger.payeeKey(payment.payee)!!

        rule.setContent {
            AppTheme {
                if (open) {
                    PaymentSheet(
                        payment = payment,
                        categories = Categories.DEFAULTS,
                        onDismiss = { open = false },
                        onCategorize = { cat, rememberPayee ->
                            payment = payment.copy(
                                categoryId = cat,
                                categorySource = if (cat != null) CategorySource.YOU else null,
                            )
                            if (rememberPayee) {
                                payeeRules = if (cat == null) payeeRules - key else payeeRules + (key to cat)
                            }
                        },
                        onWorth = {},
                        onNote = {},
                        onDeleteCash = {},
                        payeeRuleCategoryId = payeeRules[key],
                        onRememberPayee = { on ->
                            val cat = payment.categoryId
                            if (on && cat != null) payeeRules = payeeRules + (key to cat)
                            else payeeRules = payeeRules - key
                        },
                    )
                }
            }
        }

        // Starts ON for an uncategorized known payee; picking a category saves the rule.
        rule.onNode(isToggleable()).assertIsOn()
        rule.onNodeWithText("Food & dining").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("food", payment.categoryId)
        assertEquals("food", payeeRules[key])

        // Toggling it OFF removes the rule while keeping the payment's category.
        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
        assertEquals("food", payment.categoryId)
        assertNull(payeeRules[key])

        // Close and reopen the sheet: the toggle stays OFF and the category stays selected.
        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
        assertEquals("food", payment.categoryId)
    }

    @Test
    fun uncheckingBeforeCategorizingSkipsSavingRuleAndStaysOffOnReopen() {
        var open by mutableStateOf(true)
        var payment by mutableStateOf(samplePayment())
        var payeeRules by mutableStateOf(emptyMap<String, String>())
        val key = Ledger.payeeKey(payment.payee)!!

        rule.setContent {
            AppTheme {
                if (open) {
                    PaymentSheet(
                        payment = payment,
                        categories = Categories.DEFAULTS,
                        onDismiss = { open = false },
                        onCategorize = { cat, rememberPayee ->
                            payment = payment.copy(
                                categoryId = cat,
                                categorySource = if (cat != null) CategorySource.YOU else null,
                            )
                            if (rememberPayee) {
                                payeeRules = if (cat == null) payeeRules - key else payeeRules + (key to cat)
                            }
                        },
                        onWorth = {},
                        onNote = {},
                        onDeleteCash = {},
                        payeeRuleCategoryId = payeeRules[key],
                        onRememberPayee = { on ->
                            val cat = payment.categoryId
                            if (on && cat != null) payeeRules = payeeRules + (key to cat)
                            else payeeRules = payeeRules - key
                        },
                    )
                }
            }
        }

        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()

        rule.onNodeWithText("Food & dining").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("food", payment.categoryId)
        assertNull(payeeRules[key])

        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun togglingOnForCategorizedPaymentSavesRuleAndStaysOnAfterReopen() {
        var open by mutableStateOf(true)
        var payment by mutableStateOf(samplePayment(categoryId = "food", categorySource = CategorySource.YOU))
        var payeeRules by mutableStateOf(emptyMap<String, String>())
        val key = Ledger.payeeKey(payment.payee)!!

        rule.setContent {
            AppTheme {
                if (open) {
                    PaymentSheet(
                        payment = payment,
                        categories = Categories.DEFAULTS,
                        onDismiss = { open = false },
                        onCategorize = { _, _ -> },
                        onWorth = {},
                        onNote = {},
                        onDeleteCash = {},
                        payeeRuleCategoryId = payeeRules[key],
                        onRememberPayee = { on ->
                            val cat = payment.categoryId
                            if (on && cat != null) payeeRules = payeeRules + (key to cat)
                            else payeeRules = payeeRules - key
                        },
                    )
                }
            }
        }

        rule.onNode(isToggleable()).assertIsOff()
        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOn()
        assertEquals("food", payeeRules[key])

        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOn()
    }

    @Test
    fun uncheckingOnAutoCategorizedPaymentRemovesRuleAndKeepsCategory() {
        var open by mutableStateOf(true)
        var payment by mutableStateOf(samplePayment(categoryId = "food", categorySource = CategorySource.PAYEE_RULE))
        var payeeRules by mutableStateOf(mapOf("SWIGGY" to "food"))
        val key = Ledger.payeeKey(payment.payee)!!

        rule.setContent {
            AppTheme {
                if (open) {
                    PaymentSheet(
                        payment = payment,
                        categories = Categories.DEFAULTS,
                        onDismiss = { open = false },
                        onCategorize = { _, _ -> },
                        onWorth = {},
                        onNote = {},
                        onDeleteCash = {},
                        payeeRuleCategoryId = payeeRules[key],
                        onRememberPayee = { on ->
                            val cat = payment.categoryId
                            if (on && cat != null) payeeRules = payeeRules + (key to cat)
                            else {
                                if (payment.categorySource == CategorySource.PAYEE_RULE) {
                                    payment = payment.copy(categorySource = CategorySource.YOU)
                                }
                                payeeRules = payeeRules - key
                            }
                        },
                    )
                }
            }
        }

        rule.onNode(isToggleable()).assertIsOn()
        rule.onNode(isToggleable()).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
        assertEquals("food", payment.categoryId)
        assertEquals(CategorySource.YOU, payment.categorySource)
        assertNull(payeeRules[key])

        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
        assertEquals("food", payment.categoryId)
    }
}

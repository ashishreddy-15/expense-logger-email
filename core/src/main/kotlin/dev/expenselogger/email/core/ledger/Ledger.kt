package dev.expenselogger.email.core.ledger

import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.insights.SpendEvent

/** Needs keep life running; wants are choices. Used for the "needs vs wants" split. */
enum class SpendKind { NEED, WANT }

data class Category(
    val id: String,
    val name: String,
    val emoji: String,
    val kind: SpendKind,
    /** Optional monthly cap for this category. */
    val monthlyLimit: Double? = null,
    val hidden: Boolean = false,
    val builtIn: Boolean = true,
)

object Categories {
    val DEFAULTS = listOf(
        Category("food", "Food & dining", "🍽️", SpendKind.WANT),
        Category("groceries", "Groceries", "🛒", SpendKind.NEED),
        Category("transport", "Transport", "🚕", SpendKind.NEED),
        Category("shopping", "Shopping", "🛍️", SpendKind.WANT),
        Category("bills", "Bills & recharge", "💡", SpendKind.NEED),
        Category("home", "Rent & home", "🏠", SpendKind.NEED),
        Category("health", "Health", "💊", SpendKind.NEED),
        Category("fun", "Entertainment", "🎬", SpendKind.WANT),
        Category("travel", "Travel", "✈️", SpendKind.WANT),
        Category("family", "Family & gifts", "🎁", SpendKind.WANT),
        Category("education", "Education", "📚", SpendKind.NEED),
        Category("other", "Other", "📦", SpendKind.WANT),
    )
}

enum class PaymentSource { EMAIL, CASH, NOTIFICATION }

/** How the category was set: by you on this payment, or by a remembered payee rule. */
enum class CategorySource { YOU, PAYEE_RULE }

/**
 * One spend (amount > 0) or refund (amount < 0), from a bank email alert, optional UPI notification,
 * or entered by hand. Card-bill payments and own transfers never become Payments.
 */
data class Payment(
    /** Stable id: "gmail:<acct>:<x-gm-msgid>", "imap:<acct>:<uidVal>:<uid>", "notif:<id>", or "cash:<row id>". */
    val id: String,
    val timeMillis: Long,
    val amount: Double,
    val payee: String?,
    val account: String?,
    val source: PaymentSource,
    val categoryId: String?,
    val categorySource: CategorySource?,
    /** Your verdict: false = regret, true = no regret, null = not rated. */
    val worth: Boolean?,
    val note: String?,
    /** In a Need category (rent, bills, groceries…): paid because you had to, so never asked about. */
    val isNeed: Boolean = false,
    /** Paid to a payee marked as a monthly bill: set aside from the budget, implies [isNeed]. */
    val isBill: Boolean = false,
) {
    val isRefund: Boolean get() = amount < 0
    /** Still waiting for "Any regret?": a spend, not rated, and not a necessity. */
    val toRate: Boolean get() = !isRefund && worth == null && !isNeed
    val needsCategory: Boolean get() = !isRefund && categoryId == null
}

/**
 * Money put into (outflow) or taken out of savings and investments, from an email alert the parser
 * or you marked as an investment. Never spending.
 */
data class Investment(
    val messageId: String,
    val timeMillis: Long,
    val amount: Double,
    val payee: String?,
    val account: String?,
    val outflow: Boolean,
)

/** What you set on a single payment. */
data class Assignment(val paymentId: String, val categoryId: String?, val worth: Boolean?, val note: String?)

data class CashExpense(val id: Long, val timeMillis: Long, val amount: Double, val payee: String?, val note: String?)

/** A parsed email (or notification fallback) debit/refund, the minimum the ledger needs. */
data class EmailSpend(
    val messageId: String,
    val timeMillis: Long,
    val amount: Double,
    val payee: String?,
    val account: String?,
    val source: PaymentSource = PaymentSource.EMAIL,
)

object Ledger {
    fun payeeKey(p: String?): String? = Insights.normalizePayee(p).takeIf { it != Insights.UNKNOWN_PAYEE }

    fun build(
        emails: List<EmailSpend>,
        cash: List<CashExpense>,
        assignments: Map<String, Assignment>,
        payeeRules: Map<String, String>,
        categories: List<Category>,
        /** Payee keys of BILL commitments. */
        billKeys: Set<String> = emptySet(),
    ): List<Payment> {
        val known = categories.map { it.id }.toSet()
        val needs = categories.filter { it.kind == SpendKind.NEED }.map { it.id }.toSet()
        fun resolve(id: String, payee: String?): Pair<String?, CategorySource?> {
            assignments[id]?.categoryId?.takeIf { it in known }?.let { return it to CategorySource.YOU }
            payeeKey(payee)?.let { payeeRules[it] }?.takeIf { it in known }?.let { return it to CategorySource.PAYEE_RULE }
            return null to null
        }
        fun isBill(payee: String?) = payeeKey(payee)?.let { it in billKeys } == true
        val fromEmails = emails.map { e ->
            val id = e.messageId
            val (cat, src) = resolve(id, e.payee)
            val bill = isBill(e.payee)
            Payment(
                id = id,
                timeMillis = e.timeMillis,
                amount = e.amount,
                payee = e.payee,
                account = e.account,
                source = e.source,
                categoryId = cat,
                categorySource = src,
                worth = assignments[id]?.worth,
                note = assignments[id]?.note,
                isNeed = cat in needs || bill,
                isBill = bill,
            )
        }
        val fromCash = cash.map { c ->
            val id = "cash:${c.id}"
            val (cat, src) = resolve(id, c.payee)
            val bill = isBill(c.payee)
            Payment(
                id = id,
                timeMillis = c.timeMillis,
                amount = c.amount,
                payee = c.payee,
                account = null,
                source = PaymentSource.CASH,
                categoryId = cat,
                categorySource = src,
                worth = assignments[id]?.worth,
                note = assignments[id]?.note ?: c.note,
                isNeed = cat in needs || bill,
                isBill = bill,
            )
        }
        return (fromEmails + fromCash).sortedByDescending { it.timeMillis }
    }

    fun spendEvents(payments: List<Payment>): List<SpendEvent> =
        payments.map { SpendEvent(it.timeMillis, it.amount, it.payee) }
}

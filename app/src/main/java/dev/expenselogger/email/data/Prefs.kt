package dev.expenselogger.email.data

import android.content.Context
import androidx.core.content.edit
import dev.expenselogger.email.core.insights.BudgetSettings

/**
 * Small on-device preferences store.
 * Never stores IMAP passwords or App Passwords (those live exclusively in [CredentialStore]).
 */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Selected email account IDs to include in totals. Empty = all configured accounts. */
    var selectedAccountIds: Set<String>
        get() = sp.getStringSet("selected_accounts", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("selected_accounts", v.toSet()) }

    /** Allowlisted bank/card sender domains (lowercase). */
    var allowedDomains: Set<String>
        get() = sp.getStringSet("allowed_domains", null)?.map { it.lowercase() }?.toSet()
            ?: DEFAULT_BANK_DOMAINS
        set(v) = sp.edit { putStringSet("allowed_domains", v.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()) }

    /** Opt-in Tier-2 UPI app email alerts (deduplicated against bank emails). */
    var includeUpiApps: Boolean
        get() = sp.getBoolean("include_upi_apps", false)
        set(v) = sp.edit { putBoolean("include_upi_apps", v) }

    /** Address-scoped allowlist entries (e.g. Google Pay addresses, never blanket google.com). */
    var allowedAddresses: Set<String>
        get() = sp.getStringSet("allowed_addresses", null)?.map { it.lowercase() }?.toSet()
            ?: DEFAULT_UPI_ADDRESSES
        set(v) = sp.edit { putStringSet("allowed_addresses", v.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()) }

    /** Effective domain allowlist sent to IMAP fetch / pipeline, combining banks and optional UPI apps. */
    fun effectiveAllowedDomains(): Set<String> =
        if (includeUpiApps) allowedDomains + DEFAULT_UPI_DOMAINS else allowedDomains

    /** Effective address-scoped allowlist (only active when UPI apps are opted in, or explicitly added). */
    fun effectiveAllowedAddresses(): Set<String> =
        if (includeUpiApps) allowedAddresses else emptySet()

    /** How far back to look when syncing or building reports (days). */
    var lookbackDays: Int
        get() = sp.getInt("lookback_days", 90).coerceIn(7, 365)
        set(v) = sp.edit { putInt("lookback_days", v.coerceIn(7, 365)) }

    /** Periodic background sync interval in hours (1..24). */
    var syncIntervalHours: Int
        get() = sp.getInt("sync_interval_hours", 6).coerceIn(1, 24)
        set(v) = sp.edit { putInt("sync_interval_hours", v.coerceIn(1, 24)) }

    /** Only run periodic background sync over unmetered Wi-Fi. */
    var syncOnWifiOnly: Boolean
        get() = sp.getBoolean("sync_wifi_only", false)
        set(v) = sp.edit { putBoolean("sync_wifi_only", v) }

    /** Last digits of your own accounts and cards. */
    var myAccounts: Set<String>
        get() = sp.getStringSet("accounts", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("accounts", v.toSet()) }

    /** Your names for accounts: last digits -> name ("HDFC Salary"). */
    var accountNames: Map<String, String>
        get() = sp.getStringSet("account_names", emptySet()).orEmpty()
            .mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        set(v) = sp.edit { putStringSet("account_names", v.map { (k, n) -> "$k=$n" }.toSet()) }

    /** Linked numbers: other number (e.g. a debit card) -> the account it belongs to. */
    var accountAliases: Map<String, String>
        get() = sp.getStringSet("account_aliases", emptySet()).orEmpty()
            .mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        set(v) = sp.edit { putStringSet("account_aliases", v.map { (k, a) -> "$k=$a" }.toSet()) }

    /** Link suggestions you rejected, as "number>account". */
    var dismissedLinks: Set<String>
        get() = sp.getStringSet("dismissed_links", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("dismissed_links", v.toSet()) }

    /** Accounts seen in emails that you said aren't yours (not offered again). */
    var dismissedAccounts: Set<String>
        get() = sp.getStringSet("dismissed_accounts", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("dismissed_accounts", v.toSet()) }

    /** Payees that are really you (names as banks print them, UPI IDs). Stored normalised. */
    var selfPayees: Set<String>
        get() = sp.getStringSet("self_payees", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("self_payees", v.toSet()) }

    /** Email message IDs you marked as own transfer, and IDs you said are NOT own transfers. */
    var ownTransferIds: Set<String>
        get() = sp.getStringSet("own_ids", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("own_ids", v.toSet()) }

    var notOwnTransferIds: Set<String>
        get() = sp.getStringSet("not_own_ids", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("not_own_ids", v.toSet()) }

    /** Payees you said are savings or investments. Stored normalised. */
    var savingPayees: Set<String>
        get() = sp.getStringSet("saving_payees", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("saving_payees", v.toSet()) }

    /** Email message IDs you marked as saving or investing, and IDs you said are NOT. */
    var savingIds: Set<String>
        get() = sp.getStringSet("saving_ids", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("saving_ids", v.toSet()) }

    var notSavingIds: Set<String>
        get() = sp.getStringSet("not_saving_ids", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("not_saving_ids", v.toSet()) }

    /** Payee keys you said "not a bill / not a SIP" to, so they aren't suggested again. */
    var dismissedSuggestions: Set<String>
        get() = sp.getStringSet("dismissed_suggestions", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("dismissed_suggestions", v.toSet()) }

    /** Missed-SIP alerts already shown, as "<payeeKey>|<budget month start>", so each shows once. */
    var missedSavingAlerts: Set<String>
        get() = sp.getStringSet("missed_saving_alerts", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("missed_saving_alerts", v.toSet()) }

    var budget: BudgetSettings
        get() = BudgetSettings(
            monthlyBudget = sp.getFloat("budget", 0f).toDouble().takeIf { it > 0 },
            periodStartDay = sp.getInt("period_start", 1),
            monthlyIncome = sp.getFloat("income", 0f).toDouble().takeIf { it > 0 },
            hoursPerMonth = sp.getFloat("hours", 176f).toDouble(),
        )
        set(v) = sp.edit {
            putFloat("budget", (v.monthlyBudget ?: 0.0).toFloat())
            putInt("period_start", v.periodStartDay.coerceIn(1, 28))
            putFloat("income", (v.monthlyIncome ?: 0.0).toFloat())
            putFloat("hours", v.hoursPerMonth.toFloat())
        }

    /** Post a notification with today's position after a sync finds new spending. */
    var nudges: Boolean
        get() = sp.getBoolean("nudges", false)
        set(v) = sp.edit { putBoolean("nudges", v) }

    /** Independent from UPI emails; requires explicit Android notification access too. */
    var notificationFallback: Boolean
        get() = sp.getBoolean("notification_fallback", false)
        set(v) = sp.edit { putBoolean("notification_fallback", v) }

    var missedSavingEnabled: Boolean
        get() = sp.getBoolean("missed_saving_enabled", true)
        set(v) = sp.edit { putBoolean("missed_saving_enabled", v) }

    /** Evening check-in, morning brief and weekly recap. Times are minutes after midnight. */
    var reminders: ReminderSettings
        get() = ReminderSettings(
            dailyReview = sp.getBoolean("r_daily", true),
            dailyReviewAt = sp.getInt("r_daily_at", 21 * 60),
            morningBrief = sp.getBoolean("r_morning", false),
            morningBriefAt = sp.getInt("r_morning_at", 9 * 60),
            weeklyRecap = sp.getBoolean("r_weekly", true),
        )
        set(v) = sp.edit {
            putBoolean("r_daily", v.dailyReview)
            putInt("r_daily_at", v.dailyReviewAt)
            putBoolean("r_morning", v.morningBrief)
            putInt("r_morning_at", v.morningBriefAt)
            putBoolean("r_weekly", v.weeklyRecap)
        }

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit { putBoolean("onboarded", v) }

    var dismissedTips: Set<String>
        get() = sp.getStringSet("dismissed_tips", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("dismissed_tips", v.toSet()) }

    companion object {
        const val PREFS_NAME = "expense_logger_email"

        /** Gate-1 verified Tier-1 bank & card domains (RBI .bank.in + legacy domains). */
        val DEFAULT_BANK_DOMAINS: Set<String> = setOf(
            "hdfcbank.bank.in",
            "hdfc.bank.in",
            "hdfcbank.net",
            "hdfcbank.com",
            "icici.bank.in",
            "customer.icici.bank.in",
            "custcomm.icici.bank.in",
            "icicibank.com",
            "sbicard.com",
            "alerts.sbi.bank.in",
            "alerts.sbi.co.in",
            "sbi.co.in",
        )

        /** Gate-1 verified Tier-2 UPI app domains (opt-in gap fillers). */
        val DEFAULT_UPI_DOMAINS: Set<String> = setOf(
            "amazonpay.in",
            "info.paytm.com",
            "paytm.com",
            "cred.club",
            "phonepe.com",
        )

        /** Address-scoped Google Pay senders (never blanket google.com). */
        val DEFAULT_UPI_ADDRESSES: Set<String> = setOf(
            "googlepay-noreply@google.com",
            "payments-noreply@google.com",
        )
    }
}

data class ReminderSettings(
    val dailyReview: Boolean = true,
    /** Minutes after midnight, default 21:00. */
    val dailyReviewAt: Int = 21 * 60,
    val morningBrief: Boolean = false,
    val morningBriefAt: Int = 9 * 60,
    /** Sunday, at the daily-review time. */
    val weeklyRecap: Boolean = true,
)

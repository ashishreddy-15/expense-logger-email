package dev.expenselogger.email.data

import android.content.Context
import dev.expenselogger.email.core.contracts.EmailAccountConfig
import dev.expenselogger.email.core.contracts.EmailConnector
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.email.imap.GmailImapConnector
import dev.expenselogger.email.core.insights.CategoryInsights
import dev.expenselogger.email.core.insights.CategoryReport
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.insights.Insights
import dev.expenselogger.email.core.insights.Recurring
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.core.insights.SavingEvent
import dev.expenselogger.email.core.insights.Streaks
import dev.expenselogger.email.core.insights.Suggestion
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.EmailSpend
import dev.expenselogger.email.core.ledger.Investment
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.Payment
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.TxnKind
import java.time.Instant
import java.time.ZoneId

/** Everything the screens and reminders need, computed in one place so they always agree. */
data class Snapshot(
    /** All parsed email rows (account filter applied), newest first. */
    val rows: List<EmailRow>,
    val payments: List<Payment>,
    val categories: List<Category>,
    val report: Report,
    val categoryReport: CategoryReport,
    val streaks: Streaks,
    val commitments: List<Commitment> = emptyList(),
    /** "Looks like a monthly bill / SIP" suggestions. */
    val suggestions: List<Suggestion> = emptyList(),
    /** Saved payee -> category rules ("Use for all <payee> payments"). */
    val payeeRules: Map<String, String> = emptyMap(),
    /** Configured email accounts with their latest sync cursors. */
    val accounts: List<StoredEmailAccount> = emptyList(),
    /** Most recent sync timestamp across accounts (0 if never synced). */
    val lastSyncMillis: Long = 0L,
    /** Prepared with the ledger, never by a screen tap. */
    val accountReport: AccountsReport = AccountsReport(emptyList(), null, emptyList()),
)

/** Grouped Stage-1 sender discovery result for onboarding allowlist selection. */
data class DiscoveredSenderGroup(
    val domain: String,
    val sampleAddress: String,
    val displayName: String,
    val tier: EmailSenderTier,
    val isBulkOrPromo: Boolean,
    val messageCount: Int,
    val latestMillis: Long,
)

/** Sanitized sync outcome — never contains credentials, raw email bodies, or server internals. */
data class SyncSummary(
    val accountsSynced: Int,
    val newEmailsCached: Int,
    val uidValidityResets: Int,
    val errors: Map<String, SyncErrorKind> = emptyMap(),
) {
    val hasErrors: Boolean get() = errors.isNotEmpty()
    val hasTransientError: Boolean get() = errors.values.any { it == SyncErrorKind.NETWORK_OR_TIMEOUT }
}

enum class SyncErrorKind {
    MISSING_CREDENTIALS,
    AUTH_FAILED,
    NETWORK_OR_TIMEOUT,
    MAILBOX_ERROR,
}

object LedgerRepository {

    fun emailSpends(rows: List<EmailRow>): List<EmailSpend> = rows.mapNotNull { r ->
        val t = r.result as? ParseResult.Transaction ?: return@mapNotNull null
        when (t.kind) {
            TxnKind.DEBIT -> EmailSpend(r.email.id, r.email.timeMillis, t.amount, t.counterparty, t.account, r.source)
            TxnKind.REFUND -> EmailSpend(r.email.id, r.email.timeMillis, -t.amount, t.counterparty, t.account, r.source)
            else -> null
        }
    }

    /** Investments (SIP, MF, PPF...) and withdrawals from them, newest first. */
    fun investments(rows: List<EmailRow>): List<Investment> = rows.mapNotNull { r ->
        val t = r.result as? ParseResult.Transaction ?: return@mapNotNull null
        if (t.kind != TxnKind.INVESTMENT) null
        else Investment(
            messageId = r.email.id,
            timeMillis = r.email.timeMillis,
            amount = t.amount,
            payee = t.counterparty ?: savingsLabel(EmailPipeline.fusedText(r.email)),
            account = t.account,
            outflow = t.outflow,
        )
    }

    private val savingsWords = listOf(
        Regex("""\bPPF\b""", RegexOption.IGNORE_CASE) to "PPF",
        Regex("""\bNPS\b""", RegexOption.IGNORE_CASE) to "NPS",
        Regex("""\bsukanya\b|\bSSY\b""", RegexOption.IGNORE_CASE) to "Sukanya Samriddhi",
        Regex("""\bRD\b|recurring deposit""", RegexOption.IGNORE_CASE) to "Recurring deposit",
        Regex("""\bFD\b|fixed deposit|term deposit""", RegexOption.IGNORE_CASE) to "Fixed deposit",
        Regex("""\bSIP\b""", RegexOption.IGNORE_CASE) to "SIP",
        Regex("""mutual fund|\bMF\b""", RegexOption.IGNORE_CASE) to "Mutual fund",
    )

    /** When the bank names no payee ("for PPF A/c XX4321"), say what kind of saving it was. */
    fun savingsLabel(body: String): String? = savingsWords.firstOrNull { it.first.containsMatchIn(body) }?.second

    /** Pure offline build from already-loaded normalized emails. */
    fun build(
        context: Context,
        emails: List<NormalizedEmail>,
        nowMillis: Long = System.currentTimeMillis(),
        store: LedgerStore = LedgerStore.get(context),
        prefs: Prefs = Prefs(context),
        zone: ZoneId = ZoneId.systemDefault(),
        notifications: List<dev.expenselogger.email.data.notif.LoggedNotification> = emptyList(),
    ): Snapshot {
        val inputs = EmailPipeline.inputs(prefs, store)
        val rows = EmailPipeline.process(emails, inputs,
            if (prefs.notificationFallback) dev.expenselogger.email.data.notif.NotificationPipeline.rows(notifications, inputs.config) else emptyList())
        val categories = store.categories()
        val commitments = store.commitments()
        val billKeys = commitments.filter { it.kind == CommitmentKind.BILL }.map { it.payeeKey }.toSet()
        val payeeRules = store.payeeRules()
        val names = store.paymentPayees()
        val spends = emailSpends(rows).map { it.copy(payee = names[it.messageId] ?: it.payee) }
        val cash = store.cash().map { it.copy(payee = names["cash:${it.id}"] ?: it.payee) }
        val payments = Ledger.build(spends, cash, store.assignments(), payeeRules, categories, billKeys)
        val settings = prefs.budget
        val report = Insights.report(Ledger.spendEvents(payments), settings, nowMillis, zone, commitments)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val catReport = CategoryInsights.report(
            payments, categories, report.period, report.period.previous(settings.periodStartDay), today, zone,
        )
        val streaks = CategoryInsights.streaks(store.reviewedDays(), payments, settings, today, zone, commitments)
        val savings = investments(rows).map { SavingEvent(it.timeMillis, if (it.outflow) it.amount else -it.amount, it.payee) }
        val suggestions = Recurring.suggestions(
            Ledger.spendEvents(payments), savings, commitments, prefs.dismissedSuggestions, settings, today, zone,
        )
        val accounts = store.emailAccounts()
        val lastSync = accounts.maxOfOrNull { it.cursor.lastSyncMillis } ?: 0L
        return Snapshot(
            rows = rows,
            payments = payments,
            categories = categories,
            report = report,
            categoryReport = catReport,
            streaks = streaks,
            commitments = commitments,
            suggestions = suggestions,
            payeeRules = payeeRules,
            accounts = accounts,
            lastSyncMillis = lastSync,
            accountReport = Accounts.report(rows, payments, prefs.myAccounts, prefs.accountNames, prefs.dismissedAccounts,
                aliases = prefs.accountAliases, dismissedLinks = prefs.dismissedLinks,
                inPeriod = { it in report.period }, zone = zone),
        )
    }

    /**
     * Offline reparse: reads cached normalized emails from SQLite [LedgerStore] with zero network
     * access and rebuilds the full [Snapshot]. Call this after any category, mark, rule, or budget change.
     */
    fun reparse(
        context: Context,
        days: Int? = null,
        nowMillis: Long = System.currentTimeMillis(),
        store: LedgerStore = LedgerStore.get(context),
        prefs: Prefs = Prefs(context),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Snapshot {
        val lookback = days ?: prefs.lookbackDays
        val sinceMillis = (nowMillis - lookback.toLong() * 86_400_000L).coerceAtLeast(0L)
        val cached = store.cachedEmails(sinceMillis = sinceMillis)
        val notifications = if (prefs.notificationFallback && dev.expenselogger.email.data.notif.MoneyNotificationListener.hasAccess(context))
            dev.expenselogger.email.data.notif.NotificationStore.get(context).all(sinceMillis) else emptyList()
        return build(context, cached, nowMillis, store, prefs, zone, notifications)
    }

    /**
     * Stage 1 (Envelope-only) sender discovery for onboarding. Never downloads email bodies.
     * Returns sender groups sorted by financial relevance (Tier 1 first, then Tier 2, then count).
     */
    fun discoverSenders(
        account: EmailAccountConfig,
        password: String,
        sinceMillis: Long,
        connector: EmailConnector = GmailImapConnector(),
    ): List<DiscoveredSenderGroup> {
        val envelopes = connector.discoverEnvelopes(account, password, sinceMillis)
        val grouped = envelopes.groupBy { env ->
            val info = EmailNormalizationBridge.classifySender(env.fromRaw, env.hasListUnsubscribe, env.precedence)
            info.domain.ifEmpty { info.address }
        }
        return grouped.mapNotNull { (domain, list) ->
            if (domain.isBlank()) return@mapNotNull null
            val latest = list.maxBy { it.timeMillis }
            val info = EmailNormalizationBridge.classifySender(latest.fromRaw, latest.hasListUnsubscribe, latest.precedence)
            DiscoveredSenderGroup(
                domain = domain,
                sampleAddress = info.address,
                displayName = info.displayName,
                tier = info.tier,
                isBulkOrPromo = info.isBulkOrPromo,
                messageCount = list.size,
                latestMillis = latest.timeMillis,
            )
        }.sortedWith(
            compareBy<DiscoveredSenderGroup> { it.isBulkOrPromo }
                .thenBy { it.tier.ordinal }
                .thenByDescending { it.messageCount },
        )
    }

    /**
     * Stage 2 incremental sync for all configured accounts.
     * - Opens IMAP strictly READ_ONLY with BODY.PEEK[] via [connector].
     * - Persists normalized alerts in `email_cache` (primary key `msg_id` prevents duplicates even
     *   after a `UIDVALIDITY` reset).
     * - Persists updated `SyncCursor` per account.
     */
    @Synchronized
    fun syncAll(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        connector: EmailConnector = GmailImapConnector(),
        store: LedgerStore = LedgerStore.get(context),
        credentials: CredentialStore = CredentialStore(context),
        prefs: Prefs = Prefs(context),
    ): SyncSummary {
        val accounts = store.emailAccounts()
        if (accounts.isEmpty()) return SyncSummary(0, 0, 0)
        val before = if (prefs.nudges && prefs.onboarded) runCatching {
            reparse(context, nowMillis = nowMillis, store = store, prefs = prefs)
        }.getOrNull() else null

        var synced = 0
        var newEmails = 0
        var resets = 0
        val errors = linkedMapOf<String, SyncErrorKind>()

        val sinceMillis = (nowMillis - prefs.lookbackDays.toLong() * 86_400_000L).coerceAtLeast(0L)
        val senderDomains = buildFetchDomains(prefs)

        for (stored in accounts) {
            val password = credentials.getPassword(stored.config.id)
            if (password.isNullOrEmpty()) {
                errors[stored.config.id] = SyncErrorKind.MISSING_CREDENTIALS
                continue
            }
            val result = runCatching {
                connector.fetchAlerts(
                    account = stored.config,
                    password = password,
                    senderDomains = senderDomains,
                    sinceMillis = sinceMillis,
                    cursor = stored.cursor.takeIf { it.uidValidity > 0L },
                )
            }
            result.onSuccess { fetched ->
                val normalized = fetched.emails.map(EmailNormalizationBridge::normalize)
                newEmails += store.upsertCachedEmails(normalized)
                val updatedCursor = fetched.nextCursor.copy(
                    lastSyncMillis = maxOf(fetched.nextCursor.lastSyncMillis, nowMillis),
                )
                store.updateSyncCursor(stored.config.id, updatedCursor)
                if (fetched.uidValidityReset) resets++
                synced++
            }.onFailure { err ->
                errors[stored.config.id] = classifySyncError(err)
            }
        }
        // Notification failure must never turn a successful read-only sync into a failed sync.
        if (synced > 0 && prefs.onboarded && (prefs.missedSavingEnabled || before != null)) {
            val after = runCatching { reparse(context, nowMillis = nowMillis, store = store, prefs = prefs) }.getOrNull()
            if (after != null) {
                runCatching {
                    if (before != null && newEmails > 0) dev.expenselogger.email.data.reminders.PostSyncNudge.show(context, before, after, nowMillis)
                }
                runCatching { dev.expenselogger.email.data.reminders.MissedSavingAlert.check(context, snapshot = after) }
            }
        }
        return SyncSummary(
            accountsSynced = synced,
            newEmailsCached = newEmails,
            uidValidityResets = resets,
            errors = errors,
        )
    }

    private fun buildFetchDomains(prefs: Prefs): Set<String> {
        val base = prefs.effectiveAllowedDomains().toMutableSet()
        // Include domains of address-scoped allowlist entries (e.g. google.com for Google Pay)
        // only when UPI apps are opted in; EmailPipeline enforces exact address matching locally.
        if (prefs.includeUpiApps) {
            prefs.effectiveAllowedAddresses()
                .map { EmailNormalizationBridge.extractDomain(it) }
                .filter { it.isNotEmpty() }
                .forEach(base::add)
        }
        return base
    }

    internal fun classifySyncError(t: Throwable): SyncErrorKind {
        val name = t::class.java.simpleName.lowercase()
        val msg = t.message.orEmpty().lowercase()
        return when {
            "auth" in name || "authentication" in msg || "invalid credentials" in msg -> SyncErrorKind.AUTH_FAILED
            "socket" in name || "timeout" in name || "unknownhost" in name || "connect" in name || "ioexception" in name ->
                SyncErrorKind.NETWORK_OR_TIMEOUT
            else -> SyncErrorKind.MAILBOX_ERROR
        }
    }
}

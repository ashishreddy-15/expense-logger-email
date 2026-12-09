package dev.expenselogger.email.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.expenselogger.email.data.Prefs
import dev.expenselogger.email.data.EmailRow
import dev.expenselogger.email.core.insights.BudgetSettings
import dev.expenselogger.email.core.insights.Commitment
import dev.expenselogger.email.core.insights.CommitmentKind
import dev.expenselogger.email.core.insights.Report
import dev.expenselogger.email.core.insights.CategoryReport
import dev.expenselogger.email.core.insights.Streaks
import dev.expenselogger.email.data.LedgerRepository
import dev.expenselogger.email.data.IgnorePattern
import dev.expenselogger.email.data.LedgerStore
import dev.expenselogger.email.data.ReminderSettings
import dev.expenselogger.email.core.ledger.Category
import dev.expenselogger.email.core.ledger.CategorySource
import dev.expenselogger.email.core.ledger.Ledger
import dev.expenselogger.email.core.ledger.Payment
import java.time.LocalDate
import dev.expenselogger.email.core.parser.BalanceGap
import dev.expenselogger.email.core.parser.Fingerprint
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.MarkReason
import dev.expenselogger.email.core.parser.NotSpendingReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.TransactionParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val hasEmail: Boolean = false,
    val emailAccounts: List<dev.expenselogger.email.data.StoredEmailAccount> = emptyList(),
    val discovered: List<dev.expenselogger.email.data.DiscoveredSenderGroup> = emptyList(),
    val allowedDomains: Set<String> = emptySet(),
    val includeUpiApps: Boolean = false,
    val syncHours: Int = 6,
    val wifiOnly: Boolean = false,
    val myAccounts: String = "",
    /** Your names for accounts (last digits -> name). */
    val accountNames: Map<String, String> = emptyMap(),
    val accountReport: dev.expenselogger.email.data.AccountsReport = dev.expenselogger.email.data.AccountsReport(emptyList(), null, emptyList()),
    /** Accounts seen in email that you said aren't yours. */
    val dismissedAccounts: Set<String> = emptySet(),
    /** Linked numbers: other number (e.g. a debit card) -> its account. */
    val accountAliases: Map<String, String> = emptyMap(),
    /** Link suggestions you rejected ("number>account"). */
    val dismissedLinks: Set<String> = emptySet(),
    val selfPayees: String = "",
    /** Payees you said are saving or investing (normalised, sorted). */
    val savingPayees: List<String> = emptyList(),
    val lookbackDays: Int = 90,
    val syncing: Boolean = false,
    val syncProgress: String? = null,
    val cachedCount: Int = 0,
    val rows: List<EmailRow> = emptyList(),
    val reasons: Map<IgnoreReason, Int> = emptyMap(),
    val gaps: List<BalanceGap> = emptyList(),
    val message: String? = null,
    val budget: BudgetSettings = BudgetSettings(),
    val nudges: Boolean = false,
    val hasPostNotifications: Boolean = false,
    val notificationFallback: Boolean = false,
    val listenerEnabled: Boolean = false,
    val missedSavingEnabled: Boolean = true,
    /** Spending insights; null until the local ledger is loaded. */
    val report: Report? = null,
    val lastSyncMillis: Long = 0,
    /** All payments (email + cash), newest first. */
    val payments: List<Payment> = emptyList(),
    /** All categories in display order, hidden ones included (filter with !hidden for pickers). */
    val categories: List<Category> = emptyList(),
    val categoryReport: CategoryReport? = null,
    val streaks: Streaks? = null,
    /** Monthly commitments (bills set aside from the budget). */
    val commitments: List<Commitment> = emptyList(),
    /** "Looks like a monthly bill / SIP" suggestions. */
    val suggestions: List<dev.expenselogger.email.core.insights.Suggestion> = emptyList(),
    val reminders: ReminderSettings = ReminderSettings(),
    /** Message shapes you said to always ignore, newest first. */
    val ignorePatterns: List<IgnorePattern> = emptyList(),
    /** What you said about single emails (message ID -> mark). */
    val marks: Map<String, MarkReason> = emptyMap(),
    /** Last "Not spending" action, while it can still be undone: what to say in the Undo bar. */
    val undoLabel: String? = null,
    /** Saved payee -> category rules ("Use for all <payee> payments"). */
    val payeeRules: Map<String, String> = emptyMap(),
    val onboarded: Boolean = true,
    val dismissedTips: Set<String> = emptySet(),
)

class EmailViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)

    private val _state = MutableStateFlow(
        UiState(
            myAccounts = prefs.myAccounts.sorted().joinToString(", "),
            accountNames = prefs.accountNames,
            dismissedAccounts = prefs.dismissedAccounts,
            accountAliases = prefs.accountAliases,
            dismissedLinks = prefs.dismissedLinks,
            selfPayees = prefs.selfPayees.sorted().joinToString(", "),
            savingPayees = prefs.savingPayees.sorted(),
            lookbackDays = prefs.lookbackDays,
            allowedDomains = prefs.allowedDomains,
            includeUpiApps = prefs.includeUpiApps,
            syncHours = prefs.syncIntervalHours,
            wifiOnly = prefs.syncOnWifiOnly,
            budget = prefs.budget,
            nudges = prefs.nudges,
            reminders = prefs.reminders,
            onboarded = prefs.onboarded,
            dismissedTips = prefs.dismissedTips,
        ),
    )
    val state: StateFlow<UiState> = _state


    fun setBudget(b: BudgetSettings) {
        prefs.budget = b
        _state.update { it.copy(budget = prefs.budget) }
        reparse()
    }

    fun completeOnboarding() {
        prefs.onboarded = true
        _state.update { it.copy(onboarded = true) }
        dev.expenselogger.email.data.reminders.Reminders.reschedule(getApplication())
    }

    fun dismissTip(id: String) {
        val next = prefs.dismissedTips + id
        prefs.dismissedTips = next
        _state.update { it.copy(dismissedTips = next) }
    }

    // ---------------------------------------------------------------- categories & review

    private val ledger = LedgerStore.get(app)
    private var reloadJob: kotlinx.coroutines.Job? = null
    private val mutationLock = kotlinx.coroutines.sync.Mutex()

    init {
        refresh()
        viewModelScope.launch {
            dev.expenselogger.email.data.notif.NotificationStore.changes.collect { reparse() }
        }
    }

    /** Runs a store change off the main thread, then recomputes everything. */
    private fun mutate(block: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { mutationLock.withLock { block() } }
            reparse()
        }
    }

    /**
     * Set (or clear, with null) a payment's category. With [rememberPayee], future and
     * not-yet-categorised payments to the same payee get this category automatically.
     */
    fun categorize(paymentId: String, categoryId: String?, rememberPayee: Boolean) {
        val payee = _state.value.payments.firstOrNull { it.id == paymentId }?.payee
        mutate {
            ledger.setCategory(paymentId, categoryId)
            if (rememberPayee) Ledger.payeeKey(payee)?.let { ledger.setPayeeRule(it, categoryId) }
        }
    }

    /**
     * Turns "Use for all <payee> payments" on or off for a payment that already has a category.
     * Turning it off removes the payee rule while keeping this payment's own category.
     */
    fun setPayeeRule(paymentId: String, on: Boolean) {
        val p = _state.value.payments.firstOrNull { it.id == paymentId } ?: return
        val key = Ledger.payeeKey(p.payee) ?: return
        val cat = p.categoryId ?: return
        mutate {
            if (on) {
                ledger.setPayeeRule(key, cat)
            } else {
                if (p.categorySource == CategorySource.PAYEE_RULE) ledger.setCategory(paymentId, cat)
                ledger.setPayeeRule(key, null)
            }
        }
    }

    /** Marks the payment's payee as a monthly bill (expected = this payment's amount), or removes the mark. */
    fun setMonthlyBill(paymentId: String, on: Boolean) {
        val p = _state.value.payments.firstOrNull { it.id == paymentId } ?: return
        val key = Ledger.payeeKey(p.payee) ?: return
        mutate {
            if (on) ledger.upsertCommitment(Commitment(key, p.payee.orEmpty(), p.amount, CommitmentKind.BILL))
            else ledger.removeCommitment(key)
        }
    }

    fun namePayment(paymentId: String, name: String) = mutate { ledger.setPaymentPayee(paymentId, name) }

    /** Changes what a bill sets aside each month. */
    fun setBillExpected(payeeKey: String, amount: Double) {
        val c = _state.value.commitments.firstOrNull { it.payeeKey == payeeKey } ?: return
        if (amount > 0) mutate { ledger.upsertCommitment(c.copy(expected = amount)) }
    }

    fun removeBill(payeeKey: String) = mutate { ledger.removeCommitment(payeeKey) }

    /** "Add" on a suggestion: it becomes a monthly bill or SIP at the suggested amount. */
    fun acceptSuggestion(s: dev.expenselogger.email.core.insights.Suggestion) =
        mutate { ledger.upsertCommitment(Commitment(s.payeeKey, s.name, s.amount, s.kind)) }

    /** "Not a bill / Not a SIP": never suggest this payee again. */
    fun dismissSuggestion(payeeKey: String) = mutate { prefs.dismissedSuggestions = prefs.dismissedSuggestions + payeeKey }

    /** false = regret, true = no regret, null = clear. */
    fun setWorth(paymentId: String, worth: Boolean?) = mutate { ledger.setWorth(paymentId, worth) }

    fun setNote(paymentId: String, note: String?) = mutate { ledger.setNote(paymentId, note) }

    fun addCash(amount: Double, payee: String?, categoryId: String?, timeMillis: Long = System.currentTimeMillis()) = mutate {
        val id = ledger.addCash(timeMillis, amount, payee?.takeIf(String::isNotBlank), null)
        if (categoryId != null) ledger.setCategory(id, categoryId)
    }

    fun deleteCash(paymentId: String) = mutate { ledger.deleteCash(paymentId) }

    /** Marks a day as reviewed (counts toward the review streak). */
    fun markReviewed(day: LocalDate = LocalDate.now()) = mutate { ledger.markReviewed(day) }

    fun upsertCategory(c: Category) = mutate { ledger.upsertCategory(c) }

    // ---------------------------------------------------------------- "Not spending"

    private var undoAction: (() -> Unit)? = null

    private fun rowOf(paymentId: String): EmailRow? = rowCache[paymentId]
    private var rowCache: Map<String, EmailRow> = emptyMap()

    /**
     * Take an email payment out of spending. [always]: for NOT_PAYMENT, also ignore messages
     * shaped like this one; for OWN_MONEY or SAVING, treat every payment to this payee as an own transfer or as saving.
     */
    fun notSpending(paymentId: String, reason: NotSpendingReason, always: Boolean) {
        val row = rowOf(paymentId) ?: return
        val id = row.email.id
        when (reason) {
            NotSpendingReason.NOT_PAYMENT, NotSpendingReason.DUPLICATE -> {
                val before = _state.value.marks[id]
                val fp = Fingerprint.of(row.sender.domain, dev.expenselogger.email.data.EmailPipeline.fusedText(row.email))
                val addPattern = reason == NotSpendingReason.NOT_PAYMENT && always
                var added = false
                mutate {
                    ledger.setMark(id, if (reason == NotSpendingReason.DUPLICATE) MarkReason.DUPLICATE else MarkReason.NOT_PAYMENT)
                    if (addPattern) added = ledger.addIgnorePattern(
                        IgnorePattern(fp, row.sender.domain.ifEmpty { null }, dev.expenselogger.email.data.EmailPipeline.fusedText(row.email), System.currentTimeMillis()),
                    )
                }
                offerUndo(if (reason == NotSpendingReason.DUPLICATE) "Marked as duplicate" else "Marked not a payment") {
                    mutate {
                        ledger.setMark(id, before)
                        if (added) ledger.removeIgnorePattern(fp)
                    }
                }
            }
            NotSpendingReason.OWN_MONEY -> {
                val own = prefs.ownTransferIds; val notOwn = prefs.notOwnTransferIds; val payees = prefs.selfPayees
                markOwnTransfer(row, rememberPayee = always)
                offerUndo("Marked as own money") {
                    prefs.ownTransferIds = own; prefs.notOwnTransferIds = notOwn; prefs.selfPayees = payees
                    payeesChanged()
                }
            }
            NotSpendingReason.SAVING -> {
                val saving = prefs.savingIds; val notSaving = prefs.notSavingIds; val payees = prefs.savingPayees
                markSaving(row, rememberPayee = always)
                offerUndo("Moved to savings") {
                    prefs.savingIds = saving; prefs.notSavingIds = notSaving; prefs.savingPayees = payees
                    savingChanged()
                }
            }
        }
    }

    private fun offerUndo(label: String, undo: () -> Unit) {
        undoAction = undo
        _state.update { it.copy(undoLabel = label) }
    }

    fun undoLast() {
        undoAction?.invoke()
        dismissUndo()
    }

    fun dismissUndo() {
        undoAction = null
        _state.update { it.copy(undoLabel = null) }
    }

    /** Count this message again: clears your mark, and overrides "like this" and duplicate detection. */
    fun countIt(messageId: String) = mutate { ledger.setMark(messageId, MarkReason.KEEP) }

    /** Stop ignoring messages of this shape. */
    fun removeIgnorePattern(fingerprint: String) = mutate { ledger.removeIgnorePattern(fingerprint) }

    fun setReminders(r: ReminderSettings) {
        prefs.reminders = r
        _state.update { it.copy(reminders = r) }
        dev.expenselogger.email.data.reminders.Reminders.reschedule(getApplication())
    }

    fun setMissedSaving(on: Boolean) {
        prefs.missedSavingEnabled = on
        _state.update { it.copy(missedSavingEnabled = on) }
    }

    fun setNotificationFallback(on: Boolean) = mutate {
        dev.expenselogger.email.data.notif.MoneyNotificationListener.setEnabled(getApplication(), on)
        _state.update { it.copy(notificationFallback = on) }
    }

    fun clearNotifications() = mutate { dev.expenselogger.email.data.notif.NotificationStore.get(getApplication()).clear() }

    fun export() = perform("Couldn't export. Please try again.") {
        val snapshot = LedgerRepository.reparse(getApplication())
        val file = "expense-logger-${java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.csv"
        check(dev.expenselogger.email.data.CsvExport.write(getApplication(), file,
            dev.expenselogger.email.data.CsvExport.HEADER,
            dev.expenselogger.email.data.CsvExport.rows(snapshot.payments, snapshot.categories.associate { it.id to it.name })))
        "CSV saved to Downloads."
    }

    fun setNudges(on: Boolean) {
        prefs.nudges = on
        _state.update { it.copy(nudges = on) }
    }

    fun setAccounts(text: String) {
        val set = text.split(',', ' ', ';').map { it.filter(Char::isDigit) }.filter { it.length in 3..6 }.toSet()
        prefs.myAccounts = set
        _state.update { it.copy(myAccounts = set.sorted().joinToString(", ")) }
        reparse()
    }

    /** Name an account; a blank name clears it. */
    fun setAccountName(digits: String, name: String) {
        val now = prefs.accountNames.toMutableMap().apply {
            if (name.isBlank()) remove(digits) else put(digits, name.trim())
        }
        prefs.accountNames = now
        _state.update { it.copy(accountNames = now) }
    }

    /** An account found in email is yours: start counting its payments, optionally with a name. */
    fun addAccount(digits: String, name: String?) {
        if (!name.isNullOrBlank()) setAccountName(digits, name)
        setAccounts((prefs.myAccounts + digits).joinToString(","))
    }

    /** [number] (e.g. a debit card) is the same money as [account]: count it, as part of that account. */
    fun linkNumber(number: String, account: String) {
        val now = prefs.accountAliases + (number to account)
        prefs.accountAliases = now
        _state.update { it.copy(accountAliases = now) }
        setAccounts((prefs.myAccounts + number).joinToString(","))
    }

    /** [number] is its own account again. */
    fun unlinkNumber(number: String) {
        val now = prefs.accountAliases - number
        prefs.accountAliases = now
        _state.update { it.copy(accountAliases = now) }
        reparse()
    }

    /** "Card [number] is not part of [account]": don't suggest it again. */
    fun dismissLink(number: String, account: String) {
        val now = prefs.dismissedLinks + "$number>$account"
        prefs.dismissedLinks = now
        _state.update { it.copy(dismissedLinks = now) }
    }

    /** Stop counting an account and its linked numbers. [allListed] is the list to keep from (all seen, if you listed none). */
    fun stopCounting(account: String, allListed: Set<String>) {
        val linked = prefs.accountAliases.filterValues { it == account }.keys
        prefs.accountAliases = prefs.accountAliases - linked
        _state.update { it.copy(accountAliases = prefs.accountAliases) }
        setAccounts((allListed - account - linked).joinToString(","))
    }

    /** An account found in email isn't yours: stop offering it. */
    fun dismissAccount(digits: String) {
        val now = prefs.dismissedAccounts + digits
        prefs.dismissedAccounts = now
        _state.update { it.copy(dismissedAccounts = now) }
    }

    fun setSelfPayees(text: String) {
        prefs.selfPayees = text.split(',').map(TransactionParser::normalizePayee).filter { it.isNotEmpty() }.toSet()
        payeesChanged()
    }

    /** "This is money moving between my own accounts": remember the message and its payee. */
    fun markOwnTransfer(row: EmailRow) = markOwnTransfer(row, rememberPayee = true)

    fun markOwnTransfer(row: EmailRow, rememberPayee: Boolean) {
        val t = row.result as? ParseResult.Transaction ?: return
        prefs.ownTransferIds += row.email.id
        prefs.notOwnTransferIds -= row.email.id
        if (rememberPayee) t.counterparty?.let { prefs.selfPayees += TransactionParser.normalizePayee(it) }
        payeesChanged()
    }

    /** Undo: this message (and its payee) is not an own transfer. */
    fun unmarkOwnTransfer(row: EmailRow) {
        val t = row.result as? ParseResult.Transaction ?: return
        prefs.ownTransferIds -= row.email.id
        prefs.notOwnTransferIds += row.email.id
        t.counterparty?.let { prefs.selfPayees -= TransactionParser.normalizePayee(it) }
        payeesChanged()
    }

    private fun savingChanged() {
        _state.update { it.copy(savingPayees = prefs.savingPayees.sorted()) }
        reparse()
    }

    /** "This is saving or investing": remember the message and, with [rememberPayee], its payee. */
    fun markSaving(row: EmailRow, rememberPayee: Boolean) {
        val t = row.result as? ParseResult.Transaction ?: return
        prefs.savingIds += row.email.id
        prefs.notSavingIds -= row.email.id
        if (rememberPayee) t.counterparty?.let { prefs.savingPayees += TransactionParser.normalizePayee(it) }
        savingChanged()
    }

    /** "Count as spending": this message is not saving or investing. Its payee stays in your saving list (use [stopSavingPayee]). */
    fun countAsSpending(row: EmailRow) {
        prefs.savingIds -= row.email.id
        prefs.notSavingIds += row.email.id
        savingChanged()
    }

    /** Stop treating every payment to this payee as saving. */
    fun stopSavingPayee(payee: String) {
        prefs.savingPayees -= TransactionParser.normalizePayee(payee)
        savingChanged()
    }

    private fun payeesChanged() {
        _state.update { it.copy(selfPayees = prefs.selfPayees.sorted().joinToString(", ")) }
        reparse()
    }

    fun setDays(days: Int) {
        prefs.lookbackDays = days
        _state.update { it.copy(lookbackDays = prefs.lookbackDays) }
        reparse()
    }

    private fun reparse() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            val (result, marks, patterns) = withContext(Dispatchers.IO) {
                mutationLock.withLock { Triple(LedgerRepository.reparse(getApplication()), ledger.marks(), ledger.ignorePatterns()) }
            }
            rowCache = result.rows.associateBy { it.email.id }
            _state.update { it.copy(
                hasEmail = result.accounts.isNotEmpty() || result.rows.isNotEmpty(),
                emailAccounts = result.accounts, rows = result.rows, payments = result.payments,
                report = result.report, categoryReport = result.categoryReport, streaks = result.streaks,
                categories = result.categories, commitments = result.commitments, suggestions = result.suggestions,
                payeeRules = result.payeeRules, lastSyncMillis = result.lastSyncMillis,
                accountReport = result.accountReport,
                cachedCount = result.rows.size,
                marks = marks, ignorePatterns = patterns,
            ) }
        }
    }

    fun refresh() {
        val ctx = getApplication<Application>()
        _state.update { it.copy(
            hasPostNotifications = android.os.Build.VERSION.SDK_INT < 33 || androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED,
            notificationFallback = prefs.notificationFallback,
            listenerEnabled = dev.expenselogger.email.data.notif.MoneyNotificationListener.hasAccess(ctx),
            missedSavingEnabled = prefs.missedSavingEnabled,
        ) }
        dev.expenselogger.email.data.reminders.Reminders.reschedule(ctx)
        reparse()
    }

    private fun perform(failure: String, work: () -> String) {
        if (_state.value.syncing) return
        _state.update { it.copy(syncing = true, syncProgress = null, message = null) }
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) { runCatching(work).getOrElse { failure } }
            _state.update { it.copy(syncing = false, syncProgress = null, message = message) }
            reparse()
        }
    }

    fun connect(username: String, password: String, folder: String) {
        if (!EmailSetup.valid(username, password, folder)) return
        perform("Couldn't save Gmail setup on this phone. Please try again.") {
            val existing = ledger.emailAccounts().firstOrNull { it.config.username.equals(username.trim(), ignoreCase = true) }
            val account = dev.expenselogger.email.core.contracts.EmailAccountConfig(
                id = existing?.config?.id ?: java.util.UUID.randomUUID().toString(), label = username.trim(), username = username.trim(), folder = folder.trim(),
            )
            val connection = dev.expenselogger.email.core.email.imap.GmailImapConnector()
                .testConnection(account, password.replace(" ", ""))
            if (connection.isFailure) return@perform EmailSetup.connectionFailure(
                (connection.exceptionOrNull() as? dev.expenselogger.email.core.email.imap.MailboxConnectionException)?.reason)
            // Save credentials before the account so an encryption failure leaves no half-configured account.
            dev.expenselogger.email.data.CredentialStore(getApplication()).putPassword(account.id, password.replace(" ", ""))
            ledger.saveEmailAccount(account)
            dev.expenselogger.email.data.EmailSyncWorker.schedulePeriodic(getApplication())
            prefs.onboarded = true
            _state.update { it.copy(onboarded = true) }
            dev.expenselogger.email.data.reminders.Reminders.reschedule(getApplication())
            "Gmail connected. Choose Bank Email Senders, then sync."
        }
    }

    fun disconnect(id: String) = perform("Couldn't remove this email account.") {
        dev.expenselogger.email.data.CredentialStore(getApplication()).removePassword(id)
        ledger.deleteEmailAccount(id)
        if (ledger.emailAccounts().isEmpty()) dev.expenselogger.email.data.EmailSyncWorker.cancelPeriodic(getApplication())
        _state.update { it.copy(discovered = emptyList()) }
        "Email account removed from this phone."
    }

    fun sync() = perform("Couldn't sync. Please try again.") {
        val connector = dev.expenselogger.email.core.email.imap.GmailImapConnector { progress ->
            _state.update { it.copy(syncProgress = syncProgressText(progress)) }
        }
        val summary = LedgerRepository.syncAll(getApplication(), connector = connector)
        if (summary.hasErrors) "Some accounts couldn't sync. Check the App Password and connection."
        else "Sync complete. ${summary.newEmailsCached} emails added."
    }

    fun discover() = perform("Couldn't find senders. Check the App Password and connection.") {
        val groups = ledger.emailAccounts().flatMap { stored ->
            val password = dev.expenselogger.email.data.CredentialStore(getApplication()).getPassword(stored.config.id)
                ?: error("Missing credentials")
            LedgerRepository.discoverSenders(stored.config, password, System.currentTimeMillis() - prefs.lookbackDays * 86_400_000L)
        }
        _state.update { it.copy(discovered = groups.groupBy { g -> g.domain }.map { (_, rows) ->
            // A mixed group must not acquire trust from its latest non-bulk message.
            rows.first().copy(messageCount = rows.sumOf { g -> g.messageCount }, isBulkOrPromo = rows.any { g -> g.isBulkOrPromo })
        }) }
        "Sender list updated. Email bodies weren't downloaded."
    }

    fun toggleDomain(domain: String) {
        val group = _state.value.discovered.firstOrNull { it.domain == domain }
        if (!EmailSetup.canChooseDomain(domain, group)) return
        prefs.allowedDomains = prefs.allowedDomains.let { if (domain in it) it - domain else it + domain }
        _state.update { it.copy(allowedDomains = prefs.allowedDomains) }
        reparse()
    }

    fun setUpi(on: Boolean) {
        prefs.includeUpiApps = on
        _state.update { it.copy(includeUpiApps = on) }
        reparse()
    }

    fun setSchedule(hours: Int = prefs.syncIntervalHours, wifi: Boolean = prefs.syncOnWifiOnly) {
        prefs.syncIntervalHours = hours; prefs.syncOnWifiOnly = wifi
        _state.update { it.copy(syncHours = prefs.syncIntervalHours, wifiOnly = wifi) }
        if (_state.value.emailAccounts.isNotEmpty()) dev.expenselogger.email.data.EmailSyncWorker.schedulePeriodic(getApplication())
    }

    fun importEmail(uri: android.net.Uri) = perform("Couldn't import this file. Choose an .eml email or .mbox archive.") {
        val context = getApplication<Application>()
        val result = context.contentResolver.openInputStream(uri)?.use {
            // parseMbox also accepts a single RFC 822 email; no filename or body is logged.
            dev.expenselogger.email.data.MboxEmlImporter.importMbox(it, ledger)
        } ?: error("No stream")
        prefs.onboarded = true
        _state.update { it.copy(onboarded = true) }
        dev.expenselogger.email.data.reminders.Reminders.reschedule(getApplication())
        "${result.newlyCachedCount} emails imported on this phone."
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
}

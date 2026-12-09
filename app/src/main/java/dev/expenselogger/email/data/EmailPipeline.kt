package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.EmailSenderInfo
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.RawEmail
import dev.expenselogger.email.core.email.norm.EmailNormalizer
import dev.expenselogger.email.core.email.sender.EmailSender
import dev.expenselogger.email.core.insights.SpendEvent
import dev.expenselogger.email.core.parser.Analysis
import dev.expenselogger.email.core.parser.Fingerprint
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.MarkReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.ParserConfig
import dev.expenselogger.email.core.parser.SeenTxn
import dev.expenselogger.email.core.parser.TxnKind
import dev.expenselogger.email.core.parser.email.EmailDeduplicator
import dev.expenselogger.email.core.parser.email.EmailTransactionParser
import dev.expenselogger.email.core.parser.email.ParsedEmail
import dev.expenselogger.email.core.ledger.PaymentSource

/** One cached/normalized email together with its sender classification and parse outcome. */
data class EmailRow(
    val email: NormalizedEmail,
    val sender: EmailSenderInfo,
    val result: ParseResult,
    val source: PaymentSource = PaymentSource.EMAIL,
)

/**
 * Thin adapter delegating `:app` sender classification and MIME/HTML normalization directly
 * to `:core`'s [EmailSender] and [EmailNormalizer] (T03).
 */
object EmailNormalizationBridge {
    fun extractAddress(fromRaw: String): String = EmailSender.classify(fromRaw).address

    fun extractDomain(addressOrFrom: String): String =
        EmailSender.classify(addressOrFrom).domain.ifEmpty {
            addressOrFrom.substringAfter('@', "").trim().lowercase()
        }

    fun classifySender(
        fromRaw: String,
        hasListUnsubscribe: Boolean = false,
        precedence: String? = null,
    ): EmailSenderInfo = EmailSender.classify(fromRaw, hasListUnsubscribe, precedence)

    fun normalize(raw: RawEmail): NormalizedEmail {
        val normalized = EmailNormalizer.normalize(raw)
        return if (normalized.snippet.isNotBlank()) normalized
        else normalized.copy(snippet = raw.envelope.subject.trim().take(240))
    }
}

/**
 * Cached/normalized emails -> classified [EmailRow]s.
 * Shared by the screens, offline reparse, and background sync/reminders.
 */
object EmailPipeline {

    data class Inputs(
        val config: ParserConfig,
        /** Address-scoped allowlist (e.g. googlepay-noreply@google.com). */
        val allowedAddresses: Set<String> = emptySet(),
        /** Account IDs to include in final rows. Empty = all accounts. */
        val selectedAccountIds: Set<String> = emptySet(),
        val ownTransferIds: Set<String> = emptySet(),
        val notOwnTransferIds: Set<String> = emptySet(),
        /** What you said about single messages ("Not spending", or "Count it"). */
        val marks: Map<String, MarkReason> = emptyMap(),
        /** [Fingerprint]s of messages you said to ignore "and messages like this". */
        val ignoredFingerprints: Set<String> = emptySet(),
        /** Messages you said are saving or investing, and ones you said are not. */
        val savingIds: Set<String> = emptySet(),
        val notSavingIds: Set<String> = emptySet(),
    )

    fun inputs(prefs: Prefs, store: LedgerStore? = null) = Inputs(
        config = ParserConfig(
            allowedDomains = prefs.effectiveAllowedDomains(),
            myAccounts = prefs.myAccounts,
            selfPayees = prefs.selfPayees,
            savingPayees = prefs.savingPayees,
        ),
        allowedAddresses = prefs.effectiveAllowedAddresses(),
        selectedAccountIds = prefs.selectedAccountIds,
        ownTransferIds = prefs.ownTransferIds,
        notOwnTransferIds = prefs.notOwnTransferIds,
        marks = store?.marks().orEmpty(),
        ignoredFingerprints = store?.ignorePatterns()?.map { it.fingerprint }?.toSet().orEmpty(),
        savingIds = prefs.savingIds,
        notSavingIds = prefs.notSavingIds,
    )

    /** Your own say about a parsed transaction: marked, or like one you ignored. Null = leave it. */
    fun userVerdict(id: String, senderDomain: String?, text: String, input: Inputs): IgnoreReason? = when (input.marks[id]) {
        MarkReason.NOT_PAYMENT -> IgnoreReason.YOU_MARKED_NOT_PAYMENT
        MarkReason.DUPLICATE -> IgnoreReason.DUPLICATE
        MarkReason.KEEP -> null
        null -> IgnoreReason.LIKE_ONE_YOU_IGNORED.takeIf {
            input.ignoredFingerprints.isNotEmpty() && Fingerprint.of(senderDomain, text) in input.ignoredFingerprints
        }
    }

    fun process(emails: List<NormalizedEmail>, input: Inputs, notifications: List<EmailRow> = emptyList()): List<EmailRow> {
        val parsedEmails = emails.map { email ->
            val sender = EmailNormalizationBridge.classifySender(
                fromRaw = email.fromRaw,
                hasListUnsubscribe = email.hasListUnsubscribe,
            )
            val parsed = EmailTransactionParser.parse(
                email, input.config, includeUpiApps = true, allowedAddresses = input.allowedAddresses,
            )
            EmailRow(email, sender, parsed)
        }
        val firstPass = (parsedEmails + notifications).map { row ->
            val verdict = if (row.result is ParseResult.Transaction) {
                userVerdict(row.email.id, row.email.fromDomain, fusedText(row.email), input)
            } else {
                null
            }
            row.copy(result = verdict?.let { ParseResult.Ignored(it) } ?: row.result)
        }

        // Explicit "Count it" marks bypass automatic deduplication.
        val candidates = firstPass.filter { input.marks[it.email.id] != MarkReason.KEEP }
        val deduplicated = EmailDeduplicator.deduplicate(candidates.map {
            ParsedEmail(it.email, it.result, senderTier = it.sender.tier.takeIf { _ -> it.source == PaymentSource.NOTIFICATION })
        })
        val results = deduplicated.iterator()
        val afterDeduplication = firstPass.map { row ->
            if (input.marks[row.email.id] == MarkReason.KEEP) row
            else row.copy(result = results.next().result)
        }

        // Pair self-transfers across ALL accounts so debit and credit sides pair cleanly.
        val paired = Analysis.pairedSelfTransfers(
            afterDeduplication.mapNotNull { r ->
                (r.result as? ParseResult.Transaction)?.let { SeenTxn(r.email.id, r.email.timeMillis, "email", it) }
            },
            input.config.myAccounts,
        )

        return afterDeduplication
            .map { r -> r.copy(result = applyOwnTransfer(r.email.id, r.result, paired, input.ownTransferIds, input.notOwnTransferIds)) }
            .map { r -> r.copy(result = applySaving(r.email.id, r.result, input.savingIds, input.notSavingIds)) }
            .filter { it.source == PaymentSource.NOTIFICATION || input.selectedAccountIds.isEmpty() || it.email.accountId in input.selectedAccountIds }
    }

    internal fun applySaving(id: String, r: ParseResult, saving: Set<String>, notSaving: Set<String>): ParseResult {
        val t = r as? ParseResult.Transaction ?: return r
        if (t.kind !in setOf(TxnKind.DEBIT, TxnKind.CREDIT, TxnKind.INVESTMENT)) return r
        val kind = when {
            id in notSaving -> if (t.kind == TxnKind.INVESTMENT) (if (t.outflow) TxnKind.DEBIT else TxnKind.CREDIT) else t.kind
            id in saving -> TxnKind.INVESTMENT
            else -> t.kind
        }
        return t.copy(kind = kind)
    }

    private fun applyOwnTransfer(
        id: String,
        r: ParseResult,
        paired: Set<String>,
        own: Set<String>,
        notOwn: Set<String>,
    ): ParseResult {
        val t = r as? ParseResult.Transaction ?: return r
        if (t.kind !in setOf(TxnKind.DEBIT, TxnKind.CREDIT, TxnKind.SELF_TRANSFER)) return r
        val kind = when {
            id in notOwn -> if (t.outflow) TxnKind.DEBIT else TxnKind.CREDIT
            id in own || id in paired -> TxnKind.SELF_TRANSFER
            else -> t.kind
        }
        return t.copy(kind = kind)
    }

    fun fusedText(email: NormalizedEmail): String = EmailTransactionParser.fusedText(email)

    /** Spending as insights see it: debits add, refunds subtract; everything else is not spending. */
    fun spendEvents(rows: List<EmailRow>): List<SpendEvent> = rows.mapNotNull { r ->
        val t = r.result as? ParseResult.Transaction ?: return@mapNotNull null
        when (t.kind) {
            TxnKind.DEBIT -> SpendEvent(r.email.timeMillis, t.amount, t.counterparty)
            TxnKind.REFUND -> SpendEvent(r.email.timeMillis, -t.amount, t.counterparty)
            else -> null
        }
    }
}

package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.EmailSenderInfo
import dev.expenselogger.email.core.contracts.EmailSenderTier
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.RawEmail
import dev.expenselogger.email.core.insights.SpendEvent
import dev.expenselogger.email.core.parser.Analysis
import dev.expenselogger.email.core.parser.Duplicates
import dev.expenselogger.email.core.parser.Fingerprint
import dev.expenselogger.email.core.parser.IgnoreReason
import dev.expenselogger.email.core.parser.MarkReason
import dev.expenselogger.email.core.parser.ParseResult
import dev.expenselogger.email.core.parser.ParserConfig
import dev.expenselogger.email.core.parser.SeenTxn
import dev.expenselogger.email.core.parser.TransactionParser
import dev.expenselogger.email.core.parser.TxnKind
import kotlin.math.abs

/** One cached/normalized email together with its sender classification and parse outcome. */
data class EmailRow(
    val email: NormalizedEmail,
    val sender: EmailSenderInfo,
    val result: ParseResult,
)

/**
 * Lightweight on-device sender classifier & HTML-to-text normalizer used by `:app` until Gate 2
 * wires T03's `:core` `EmailSender` and `EmailNormalizer` directly. Follows `docs/ARCHITECTURE.md` §5.
 */
object EmailNormalizationBridge {
    private val addrRegex = Regex("""([A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,})""")
    private val scriptOrStyleRegex = Regex("""<(script|style|head)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val blockTagRegex = Regex("""</?(?:tr|p|div|br|li|h[1-6]|table)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val cellTagRegex = Regex("""</?(?:td|th)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val anyTagRegex = Regex("""<[^>]+>""")
    private val multiSpaceRegex = Regex("""[ \t]+""")
    private val multiNewlineRegex = Regex("""\n{3,}""")

    private val promoSubdomainPrefixes = setOf(
        "mailers", "offers", "communications", "digest", "promo", "newsletter", "marketing",
    )

    private val promoExactDomains = setOf(
        "mycardshdfcbank.co",
        "amazon.in",
        "amazonmusic.com",
    )

    private val investmentDomains = setOf(
        "groww.in",
        "reportsmailer.zerodha.net",
        "mailer.zerodha.com",
        "zerodha.com",
        "kfintech.com",
        "camsonline.com",
        "comm.icicipruamc.com",
        "update.hdfcsky.com",
        "update.hdfcsky.in",
    )

    fun extractAddress(fromRaw: String): String =
        addrRegex.find(fromRaw)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()

    fun extractDomain(address: String): String =
        address.substringAfter('@', "").trim().lowercase()

    fun extractDisplayName(fromRaw: String): String {
        val beforeAngle = fromRaw.substringBefore('<').trim().trim('"', '\'')
        return if (beforeAngle.contains('@')) "" else beforeAngle
    }

    fun rootDomain(domain: String): String {
        val parts = domain.lowercase().split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return domain.lowercase()
        val lastTwo = "${parts[parts.size - 2]}.${parts.last()}"
        val multiPartTlds = setOf("co.in", "bank.in", "org.in", "ac.in", "net.in", "com.in")
        return if (lastTwo in multiPartTlds && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun classifySender(
        fromRaw: String,
        hasListUnsubscribe: Boolean = false,
        precedence: String? = null,
    ): EmailSenderInfo {
        val address = extractAddress(fromRaw)
        val domain = extractDomain(address)
        val display = extractDisplayName(fromRaw)
        val root = rootDomain(domain)
        val firstLabel = domain.substringBefore('.')
        val bulkPrecedence = precedence?.trim()?.lowercase() in setOf("bulk", "list", "junk")
        val isPromoDomain = firstLabel in promoSubdomainPrefixes || domain in promoExactDomains
        val isBulkOrPromo = isPromoDomain || bulkPrecedence || (hasListUnsubscribe && domain !in Prefs.DEFAULT_BANK_DOMAINS)

        val tier = when {
            isPromoDomain -> EmailSenderTier.UNKNOWN
            domain in Prefs.DEFAULT_BANK_DOMAINS -> EmailSenderTier.BANK_OR_CARD
            domain in investmentDomains -> EmailSenderTier.INVESTMENT
            domain in Prefs.DEFAULT_UPI_DOMAINS || address in Prefs.DEFAULT_UPI_ADDRESSES -> EmailSenderTier.UPI_APP
            else -> EmailSenderTier.UNKNOWN
        }
        return EmailSenderInfo(
            raw = fromRaw,
            displayName = display,
            address = address,
            domain = domain,
            rootDomain = root,
            tier = tier,
            isBulkOrPromo = isBulkOrPromo,
        )
    }

    fun normalize(raw: RawEmail): NormalizedEmail {
        val env = raw.envelope
        val address = extractAddress(env.fromRaw)
        val domain = extractDomain(address)
        val plain = raw.plainBody?.trim().orEmpty()
        val htmlText = raw.htmlBody?.let(::stripHtml).orEmpty()
        val chosen = when {
            plain.length >= 40 -> plain
            htmlText.isNotEmpty() -> htmlText
            else -> plain
        }
        val cleaned = cleanWhitespace(chosen)
        val capped = LedgerStore.truncateUtf8(cleaned, LedgerStore.MAX_CACHED_BODY_BYTES)
        val snippetSource = if (capped.isNotBlank()) capped else env.subject
        val snippet = snippetSource.replace('\n', ' ').replace(multiSpaceRegex, " ").trim().take(240)
        return NormalizedEmail(
            id = env.id,
            accountId = env.accountId,
            timeMillis = env.timeMillis,
            fromRaw = env.fromRaw,
            fromAddress = address,
            fromDomain = domain,
            subject = env.subject.trim(),
            cleanBody = capped,
            snippet = snippet,
            hasListUnsubscribe = env.hasListUnsubscribe,
            hasPdfAttachment = raw.hasPdfAttachment,
        )
    }

    internal fun stripHtml(html: String): String {
        val noScripts = scriptOrStyleRegex.replace(html, " ")
        val withBreaks = blockTagRegex.replace(noScripts, "\n")
        val withCells = cellTagRegex.replace(withBreaks, " ")
        val noTags = anyTagRegex.replace(withCells, "")
        return decodeHtmlEntities(noTags)
    }

    private fun decodeHtmlEntities(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#8377;", "₹")
        .replace("&rsquo;", "'")
        .replace("&lsquo;", "'")

    private fun cleanWhitespace(s: String): String = s
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .map { multiSpaceRegex.replace(it, " ").trim() }
        .joinToString("\n")
        .let { multiNewlineRegex.replace(it, "\n\n").trim() }
}

/**
 * Cached/normalized emails -> classified [EmailRow]s.
 * Shared by the screens, offline reparse, and background sync/reminders.
 */
object EmailPipeline {

    private val statementGuard = Regex(
        """\b(?:total amount due|minimum amount due|statement for the period|e-?statement|monthly statement|credit card statement|account statement)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val completedDebitVerb = Regex(
        """\b(?:debited|spent|withdrawn|deducted|paid|reversed|refunded)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val rawVpaLike = Regex("""^[\w.*\-]+@[\w.\-]+$""")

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

    fun process(emails: List<NormalizedEmail>, input: Inputs): List<EmailRow> {
        val firstPass = emails.map { email ->
            val sender = EmailNormalizationBridge.classifySender(
                fromRaw = email.fromRaw,
                hasListUnsubscribe = email.hasListUnsubscribe,
            )
            val fused = fusedText(email)
            val parsed = parseOne(email, sender, fused, input)
            val verdict = if (parsed is ParseResult.Transaction) {
                userVerdict(email.id, email.fromDomain, fused, input)
            } else {
                null
            }
            EmailRow(email, sender, verdict?.let { ParseResult.Ignored(it) } ?: parsed)
        }

        // Pass 1 dedup: same reference/UTR (Tier 1 beats Tier 2) or identical text within 3 minutes.
        val dups = Duplicates.find(
            firstPass.mapNotNull { r ->
                val t = r.result as? ParseResult.Transaction ?: return@mapNotNull null
                if (input.marks[r.email.id] == MarkReason.KEEP) null
                else Duplicates.Item(r.email.id, r.email.timeMillis, fusedText(r.email), t, r.sender.tier)
            },
        )
        val afterExactDup = firstPass.map { r ->
            if (r.email.id in dups) r.copy(result = ParseResult.Ignored(IgnoreReason.DUPLICATE)) else r
        }

        // Pass 2 dedup: cross-tier match within 5 minutes for identical (amount, outflow) —
        // Tier 1 (BANK_OR_CARD) wins over Tier 2 (UPI_APP), optionally enriching missing/raw-VPA payee.
        val afterCrossTier = deduplicateCrossTier(afterExactDup, input.marks)

        // Pair self-transfers across ALL accounts so debit and credit sides pair cleanly.
        val paired = Analysis.pairedSelfTransfers(
            afterCrossTier.mapNotNull { r ->
                (r.result as? ParseResult.Transaction)?.let { SeenTxn(r.email.id, r.email.timeMillis, "email", it) }
            },
            input.config.myAccounts,
        )

        return afterCrossTier
            .map { r -> r.copy(result = applyOwnTransfer(r.email.id, r.result, paired, input.ownTransferIds, input.notOwnTransferIds)) }
            .map { r -> r.copy(result = applySaving(r.email.id, r.result, input.savingIds, input.notSavingIds)) }
            .filter { input.selectedAccountIds.isEmpty() || it.email.accountId in input.selectedAccountIds }
    }

    private fun parseOne(
        email: NormalizedEmail,
        sender: EmailSenderInfo,
        fused: String,
        input: Inputs,
    ): ParseResult {
        if (sender.isBulkOrPromo) return ParseResult.Ignored(IgnoreReason.BULK_OR_PROMO)
        if (!isSenderAllowed(sender, input.config.allowedDomains, input.allowedAddresses)) {
            return ParseResult.Ignored(IgnoreReason.NOT_BANK_SENDER)
        }
        if (statementGuard.containsMatchIn(fused) && !completedDebitVerb.containsMatchIn(fused)) {
            return ParseResult.Ignored(IgnoreReason.STATEMENT)
        }
        return TransactionParser.parseContent(fused, input.config)
    }

    internal fun isSenderAllowed(
        sender: EmailSenderInfo,
        allowedDomains: Set<String>,
        allowedAddresses: Set<String>,
    ): Boolean {
        if (allowedDomains.isEmpty() && allowedAddresses.isEmpty()) return true
        val address = sender.address.lowercase()
        val domain = sender.domain.lowercase()
        if (address.isNotEmpty() && address in allowedAddresses) return true
        if (domain.isNotEmpty() && domain in allowedDomains) return true
        return false
    }

    private fun deduplicateCrossTier(
        rows: List<EmailRow>,
        marks: Map<String, MarkReason>,
        windowMillis: Long = 5 * 60_000L,
    ): List<EmailRow> {
        val tier1Indices = rows.indices.filter { i ->
            rows[i].sender.tier == EmailSenderTier.BANK_OR_CARD && rows[i].result is ParseResult.Transaction
        }
        if (tier1Indices.isEmpty()) return rows

        val mutable = rows.toMutableList()
        val matchedTier1 = mutableSetOf<Int>()

        for (i in mutable.indices) {
            val row = mutable[i]
            if (row.sender.tier != EmailSenderTier.UPI_APP) continue
            if (marks[row.email.id] == MarkReason.KEEP) continue
            val t2 = row.result as? ParseResult.Transaction ?: continue

            val matchIdx = tier1Indices.firstOrNull { j ->
                if (j in matchedTier1) return@firstOrNull false
                val t1Row = mutable[j]
                val t1 = t1Row.result as? ParseResult.Transaction ?: return@firstOrNull false
                t1.outflow == t2.outflow &&
                    abs(t1.amount - t2.amount) < 0.01 &&
                    abs(t1Row.email.timeMillis - row.email.timeMillis) <= windowMillis
            } ?: continue

            matchedTier1 += matchIdx
            // Enrich missing or raw-VPA counterparty on Tier-1 with Tier-2's cleaner merchant label.
            val t1Row = mutable[matchIdx]
            val t1 = t1Row.result as ParseResult.Transaction
            val t2Party = t2.counterparty?.takeIf { it.isNotBlank() && !rawVpaLike.matches(it) }
            if (t2Party != null && (t1.counterparty.isNullOrBlank() || rawVpaLike.matches(t1.counterparty!!))) {
                mutable[matchIdx] = t1Row.copy(result = t1.copy(counterparty = t2Party))
            }
            mutable[i] = row.copy(result = ParseResult.Ignored(IgnoreReason.DUPLICATE))
        }
        return mutable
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

    fun fusedText(email: NormalizedEmail): String =
        if (email.subject.isBlank()) email.cleanBody
        else if (email.cleanBody.isBlank()) email.subject
        else "${email.subject}\n${email.cleanBody}"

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

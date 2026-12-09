package dev.expenselogger.email.core.contracts

/**
 * Frozen data contracts shared between `:core`, `:probe`, `:app` (Android), and the future
 * `:desktop` edition.
 *
 * RULE: Do not change existing field names/signatures without coordinating in `docs/HANDOFF.md`
 * and updating `docs/ARCHITECTURE.md`. Zero `android.*` imports allowed anywhere in `:core`.
 */

/** Configuration for one read-only IMAP mailbox (no credentials stored here). */
data class EmailAccountConfig(
    val id: String,
    val label: String,
    val host: String = "imap.gmail.com",
    val port: Int = 993,
    val username: String,
    /** Mailbox folder or Gmail label (e.g. "INBOX" or "BankAlerts"). */
    val folder: String = "INBOX",
    /** When true and host is Gmail, connectors may use X-GM-RAW and X-GM-MSGID extensions. */
    val useGmailExtensions: Boolean = true,
)

/** Incremental IMAP sync cursor persisted locally per [EmailAccountConfig.id]. */
data class SyncCursor(
    val uidValidity: Long = 0L,
    val lastUid: Long = 0L,
    val lastSyncMillis: Long = 0L,
)

/**
 * Header-only envelope returned during Stage 1 Sender Discovery so personal email bodies
 * are never downloaded.
 */
data class EmailEnvelope(
    /** Stable cross-platform ID: "gmail:<x-gm-msgid>" or "imap:<acct>:<uidValidity>:<uid>". */
    val id: String,
    val accountId: String,
    val uid: Long,
    val gmailMsgId: Long? = null,
    val messageIdHeader: String? = null,
    val timeMillis: Long,
    val fromRaw: String,
    val subject: String,
    val hasListUnsubscribe: Boolean = false,
    val precedence: String? = null,
)

/** Raw MIME-decoded email payload fetched only for allowlisted senders or scoped folders. */
data class RawEmail(
    val envelope: EmailEnvelope,
    val plainBody: String? = null,
    val htmlBody: String? = null,
    val hasPdfAttachment: Boolean = false,
)

/** Sender priority tier used for Bank-wins-over-UPI-app deduplication. */
enum class EmailSenderTier {
    /** Authoritative bank or card issuer (HDFC, ICICI, SBI, SBI Card, etc.). */
    BANK_OR_CARD,
    /** Broker, mutual fund registrar, or investment platform (Zerodha, Groww, CAMS, KFintech). */
    INVESTMENT,
    /** UPI/wallet app alert (GPay, PhonePe, Paytm, CRED, Amazon Pay); gap-filler only. */
    UPI_APP,
    UNKNOWN,
}

/** Classified email sender extracted from a `From` header. */
data class EmailSenderInfo(
    val raw: String,
    val displayName: String,
    val address: String,
    val domain: String,
    val rootDomain: String,
    val tier: EmailSenderTier,
    val isBulkOrPromo: Boolean,
)

/**
 * Sanitized, HTML-flattened representation stored in local `email_cache` and fed to the parser.
 * Bodies are capped (e.g. <= 16 KB) and stripped of scripts, styles, and legal/promo footers.
 */
data class NormalizedEmail(
    val id: String,
    val accountId: String,
    val timeMillis: Long,
    val fromRaw: String,
    val fromAddress: String,
    val fromDomain: String,
    val subject: String,
    val cleanBody: String,
    /** Short human-readable excerpt shown in "Show the email" with parsed values highlighted. */
    val snippet: String,
    val hasListUnsubscribe: Boolean = false,
    val hasPdfAttachment: Boolean = false,
)

/** Result of a read-only incremental alert fetch. */
data class FetchResult(
    val emails: List<RawEmail>,
    val nextCursor: SyncCursor,
    val uidValidityReset: Boolean = false,
)

/**
 * Read-only email transport abstraction.
 *
 * Security invariants for all implementations:
 * 1. Always open folders strictly READ_ONLY (`EXAMINE`, never `SELECT`).
 * 2. Always fetch using `BODY.PEEK[]` so unread (`\Seen`) flags are never altered.
 * 3. Never log passwords, tokens, or raw email bodies.
 */
interface EmailConnector {
    fun testConnection(account: EmailAccountConfig, password: String): Result<Unit>

    fun listFolders(account: EmailAccountConfig, password: String): List<String>

    /** Stage 1: Envelope + minimal bulk-header fetch only; never downloads bodies. */
    fun discoverEnvelopes(
        account: EmailAccountConfig,
        password: String,
        sinceMillis: Long,
    ): List<EmailEnvelope>

    /** Stage 2: Fetch bodies strictly for allowlisted [senderDomains] (or entire scoped folder if empty). */
    fun fetchAlerts(
        account: EmailAccountConfig,
        password: String,
        senderDomains: Set<String>,
        sinceMillis: Long,
        cursor: SyncCursor? = null,
    ): FetchResult
}

package dev.expenselogger.email.data

import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.RawEmail
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

/** Outcome of importing one `.eml` or `.mbox` stream into [LedgerStore]. */
data class ImportSummary(
    val parsedCount: Int,
    val newlyCachedCount: Int,
    val skippedCount: Int,
)

/**
 * Pure-JVM / Android offline importer for RFC 822 `.eml` files and Unix `.mbox` archives.
 *
 * Security & memory invariants:
 * - Never buffers or persists binary/PDF attachments (only sets [NormalizedEmail.hasPdfAttachment]).
 * - Streams `.mbox` line-by-line with a per-message text cap so large exports cannot OOM the app.
 * - Generates deterministic `"import:<sha256-16>"` IDs so re-importing the same file is idempotent.
 */
object MboxEmlImporter {
    const val IMPORT_ACCOUNT_ID = "local-import"
    private const val MAX_SINGLE_MESSAGE_CHARS = 256 * 1024
    private val rfc2047Regex = Regex("""=\?([^?]+)\?([bBqQ])\?([^?]*)\?=""")
    private val boundaryRegex = Regex("""boundary\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
    private val charsetRegex = Regex("""charset\s*=\s*(?:"([^"]+)"|([^;\s]+))""", RegexOption.IGNORE_CASE)
    private val mboxSeparatorRegex = Regex("""^From \S+ .*""")

    /** Parse a single `.eml` message stream into a [NormalizedEmail], or null if empty/malformed. */
    fun parseEml(
        input: InputStream,
        accountId: String = IMPORT_ACCOUNT_ID,
        fallbackTimeMillis: Long = System.currentTimeMillis(),
    ): NormalizedEmail? {
        val text = readBounded(input, MAX_SINGLE_MESSAGE_CHARS)
        if (text.isBlank()) return null
        return parseMessageText(text, accountId, fallbackTimeMillis)
    }

    /** Parse a Unix `.mbox` archive stream into a list of [NormalizedEmail]s. */
    fun parseMbox(
        input: InputStream,
        accountId: String = IMPORT_ACCOUNT_ID,
        fallbackTimeMillis: Long = System.currentTimeMillis(),
    ): List<NormalizedEmail> {
        val out = mutableListOf<NormalizedEmail>()
        val current = StringBuilder()
        var inMessage = false

        fun flush() {
            if (current.isNotEmpty()) {
                parseMessageText(current.toString(), accountId, fallbackTimeMillis)?.let(out::add)
                current.setLength(0)
            }
        }

        BufferedReader(InputStreamReader(input, StandardCharsets.ISO_8859_1)).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                if (mboxSeparatorRegex.matches(line)) {
                    flush()
                    inMessage = true
                    continue
                }
                if (!inMessage) {
                    // Support files that start directly with headers (single .eml passed to parseMbox)
                    if (line.isBlank()) continue
                    inMessage = true
                }
                if (current.length < MAX_SINGLE_MESSAGE_CHARS) {
                    // Unescape mboxrd/mboxo ">From " quoting
                    val unescaped = if (line.startsWith(">") && line.dropWhile { it == '>' }.startsWith("From ")) {
                        line.substring(1)
                    } else {
                        line
                    }
                    current.append(unescaped).append('\n')
                }
            }
        }
        flush()
        return out
    }

    /** Imports an `.eml` stream directly into [LedgerStore]. */
    fun importEml(
        input: InputStream,
        store: LedgerStore,
        accountId: String = IMPORT_ACCOUNT_ID,
        fallbackTimeMillis: Long = System.currentTimeMillis(),
    ): ImportSummary {
        val parsed = parseEml(input, accountId, fallbackTimeMillis)
            ?: return ImportSummary(parsedCount = 0, newlyCachedCount = 0, skippedCount = 1)
        val newlyCached = store.upsertCachedEmails(listOf(parsed))
        return ImportSummary(parsedCount = 1, newlyCachedCount = newlyCached, skippedCount = 0)
    }

    /** Imports an `.mbox` stream directly into [LedgerStore]. */
    fun importMbox(
        input: InputStream,
        store: LedgerStore,
        accountId: String = IMPORT_ACCOUNT_ID,
        fallbackTimeMillis: Long = System.currentTimeMillis(),
    ): ImportSummary {
        val parsed = parseMbox(input, accountId, fallbackTimeMillis)
        val newlyCached = store.upsertCachedEmails(parsed)
        return ImportSummary(parsedCount = parsed.size, newlyCachedCount = newlyCached, skippedCount = 0)
    }

    internal fun parseMessageText(
        rawText: String,
        accountId: String,
        fallbackTimeMillis: Long,
    ): NormalizedEmail? {
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val splitIdx = normalized.indexOf("\n\n")
        val headerBlock = if (splitIdx >= 0) normalized.substring(0, splitIdx) else normalized
        val bodyBlock = if (splitIdx >= 0) normalized.substring(splitIdx + 2) else ""

        val headers = parseHeaders(headerBlock)
        val fromRaw = decodeRfc2047(headers["from"].orEmpty()).trim()
        val subject = decodeRfc2047(headers["subject"].orEmpty()).trim()
        if (fromRaw.isEmpty() && subject.isEmpty() && bodyBlock.isBlank()) return null

        val messageIdHeader = headers["message-id"]?.trim()?.takeIf { it.isNotEmpty() }
        val timeMillis = headers["date"]?.let(::parseRfcDate) ?: fallbackTimeMillis
        val hasListUnsubscribe = headers.containsKey("list-unsubscribe")
        val precedence = headers["precedence"]?.trim()?.takeIf { it.isNotEmpty() }

        val extracted = extractBodyParts(
            contentType = headers["content-type"].orEmpty(),
            transferEncoding = headers["content-transfer-encoding"].orEmpty(),
            body = bodyBlock,
            depth = 0,
        )

        val stableId = stableImportId(
            accountId = accountId,
            messageIdHeader = messageIdHeader,
            fromRaw = fromRaw,
            timeMillis = timeMillis,
            subject = subject,
            bodyPreview = (extracted.plain ?: extracted.html).orEmpty().take(200),
        )

        val rawEmail = RawEmail(
            envelope = EmailEnvelope(
                id = stableId,
                accountId = accountId,
                uid = 0L,
                gmailMsgId = null,
                messageIdHeader = messageIdHeader,
                timeMillis = timeMillis,
                fromRaw = fromRaw,
                subject = subject,
                hasListUnsubscribe = hasListUnsubscribe,
                precedence = precedence,
            ),
            plainBody = extracted.plain,
            htmlBody = extracted.html,
            hasPdfAttachment = extracted.hasPdf,
        )
        return EmailNormalizationBridge.normalize(rawEmail)
    }

    private data class ExtractedParts(
        val plain: String? = null,
        val html: String? = null,
        val hasPdf: Boolean = false,
    )

    private fun extractBodyParts(
        contentType: String,
        transferEncoding: String,
        body: String,
        depth: Int,
    ): ExtractedParts {
        if (depth > 5) return ExtractedParts()
        val lowerCt = contentType.lowercase()

        if (lowerCt.contains("application/pdf")) {
            return ExtractedParts(hasPdf = true)
        }
        if (lowerCt.startsWith("multipart/")) {
            val boundary = boundaryRegex.find(contentType)?.let { m ->
                m.groupValues[1].ifEmpty { m.groupValues[2] }
            } ?: return ExtractedParts()
            val delimiter = "--$boundary"
            val parts = body.split(delimiter)
            var plain: String? = null
            var html: String? = null
            var hasPdf = false
            for (part in parts.drop(1)) {
                val trimmed = part.trimStart('\n')
                if (trimmed.startsWith("--")) break
                val sep = trimmed.indexOf("\n\n")
                if (sep < 0) continue
                val pHeaders = parseHeaders(trimmed.substring(0, sep))
                val pBody = trimmed.substring(sep + 2).trimEnd('\n')
                val pCt = pHeaders["content-type"].orEmpty()
                val pDisp = pHeaders["content-disposition"].orEmpty().lowercase()
                if (pCt.lowercase().contains("application/pdf") || pDisp.contains(".pdf")) {
                    hasPdf = true
                    continue
                }
                if (pDisp.startsWith("attachment")) continue
                val sub = extractBodyParts(pCt, pHeaders["content-transfer-encoding"].orEmpty(), pBody, depth + 1)
                if (plain == null && !sub.plain.isNullOrBlank()) plain = sub.plain
                if (html == null && !sub.html.isNullOrBlank()) html = sub.html
                if (sub.hasPdf) hasPdf = true
            }
            return ExtractedParts(plain = plain, html = html, hasPdf = hasPdf)
        }

        // Non-multipart leaf
        val isHtml = lowerCt.startsWith("text/html")
        val isPlain = lowerCt.isBlank() || lowerCt.startsWith("text/plain")
        if (!isHtml && !isPlain) return ExtractedParts()

        val charset = extractCharset(contentType)
        val decoded = decodeTransferEncoding(body, transferEncoding, charset)
        return if (isHtml) ExtractedParts(html = decoded) else ExtractedParts(plain = decoded)
    }

    private fun parseHeaders(block: String): Map<String, String> {
        val unfolded = mutableListOf<String>()
        for (line in block.split('\n')) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfolded.isNotEmpty()) {
                unfolded[unfolded.lastIndex] = unfolded.last() + " " + line.trim()
            } else if (line.contains(':')) {
                unfolded += line
            }
        }
        val map = LinkedHashMap<String, String>()
        for (line in unfolded) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            map.putIfAbsent(name, value)
        }
        return map
    }

    private fun extractCharset(contentType: String): Charset {
        val raw = charsetRegex.find(contentType)?.let { m ->
            m.groupValues[1].ifEmpty { m.groupValues[2] }
        } ?: return StandardCharsets.UTF_8
        return runCatching { Charset.forName(raw) }.getOrDefault(StandardCharsets.UTF_8)
    }

    private fun decodeTransferEncoding(body: String, encoding: String, charset: Charset): String {
        return when (encoding.trim().lowercase()) {
            "base64" -> {
                val compact = body.replace(Regex("""\s+"""), "")
                runCatching { String(Base64.getMimeDecoder().decode(compact), charset) }.getOrDefault(body)
            }
            "quoted-printable" -> decodeQuotedPrintable(body, charset)
            else -> body
        }
    }

    internal fun decodeQuotedPrintable(input: String, charset: Charset = StandardCharsets.UTF_8): String {
        val softRemoved = input.replace("=\n", "")
        val out = ByteArrayOutputStream(softRemoved.length)
        var i = 0
        while (i < softRemoved.length) {
            val c = softRemoved[i]
            if (c == '=' && i + 2 < softRemoved.length) {
                val hex = softRemoved.substring(i + 1, i + 3)
                val byte = hex.toIntOrNull(16)
                if (byte != null) {
                    out.write(byte)
                    i += 3
                    continue
                }
            }
            out.write(c.code and 0xFF)
            i++
        }
        return String(out.toByteArray(), charset)
    }

    internal fun decodeRfc2047(header: String): String =
        rfc2047Regex.replace(header) { m ->
            val charset = runCatching { Charset.forName(m.groupValues[1]) }.getOrDefault(StandardCharsets.UTF_8)
            val enc = m.groupValues[2].uppercase()
            val data = m.groupValues[3]
            when (enc) {
                "B" -> runCatching { String(Base64.getDecoder().decode(data), charset) }.getOrDefault(m.value)
                "Q" -> decodeQuotedPrintable(data.replace('_', ' '), charset)
                else -> m.value
            }
        }

    internal fun parseRfcDate(raw: String): Long? {
        // Strip parenthesized timezone comments like "(IST)" or "(UTC)"
        val cleaned = raw.replace(Regex("""\s*\([^)]*\)"""), "").trim()
        return runCatching {
            ZonedDateTime.parse(cleaned, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrNull()
    }

    private fun stableImportId(
        accountId: String,
        messageIdHeader: String?,
        fromRaw: String,
        timeMillis: Long,
        subject: String,
        bodyPreview: String,
    ): String {
        val material = if (!messageIdHeader.isNullOrBlank()) {
            "$accountId|msgid|$messageIdHeader"
        } else {
            "$accountId|$fromRaw|$timeMillis|$subject|$bodyPreview"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "import:$hex"
    }

    private fun readBounded(input: InputStream, maxChars: Int): String {
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(input, StandardCharsets.ISO_8859_1)).use { reader ->
            val buf = CharArray(4096)
            while (sb.length < maxChars) {
                val n = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
                if (n <= 0) break
                sb.append(buf, 0, n)
            }
        }
        return sb.toString()
    }
}

package dev.expenselogger.email.core.email.norm

import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.NormalizedEmail
import dev.expenselogger.email.core.contracts.RawEmail
import dev.expenselogger.email.core.email.sender.EmailSender
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.internet.ContentType
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.nio.charset.Charset

/** Local-only MIME/HTML normalization. Sender eligibility remains the pipeline's decision. */
object EmailNormalizer {
    const val MAX_BODY_BYTES = 16 * 1024
    private const val MAX_INPUT_CHARS = 256 * 1024
    private const val MAX_PARTS = 256
    private const val MAX_DEPTH = 20

    fun normalize(raw: RawEmail): NormalizedEmail {
        val envelope = raw.envelope
        val sender = EmailSender.classify(envelope)
        val plain = cleanLines(raw.plainBody.orEmpty().take(MAX_INPUT_CHARS))
        val body = utf8Prefix(plain.ifBlank { flattenHtml(raw.htmlBody.orEmpty().take(MAX_INPUT_CHARS)) }, MAX_BODY_BYTES)
        return NormalizedEmail(
            id = envelope.id, accountId = envelope.accountId, timeMillis = envelope.timeMillis,
            fromRaw = envelope.fromRaw, fromAddress = sender.address, fromDomain = sender.domain,
            subject = envelope.subject, cleanBody = body,
            snippet = utf8Prefix(body.replace(Regex("\\s+"), " ").trim(), 240),
            hasListUnsubscribe = envelope.hasListUnsubscribe, hasPdfAttachment = raw.hasPdfAttachment,
        )
    }

    /** For already-local MIME (e.g. imports). Network callers must configure READ_ONLY and PEEK first. */
    fun normalize(envelope: EmailEnvelope, mime: Part): NormalizedEmail = normalize(decode(envelope, mime))

    /** Jakarta Mail decodes transfer encoding; text readers decode the declared MIME charset. */
    fun decode(envelope: EmailEnvelope, mime: Part): RawEmail {
        val plain = StringBuilder()
        val html = StringBuilder()
        var pdf = false
        var visited = 0
        fun read(part: Part, depth: Int) {
            if (depth > MAX_DEPTH || ++visited > MAX_PARTS) return
            if (part.isMimeType("application/pdf")) { pdf = true; return }
            // Named text attachments and forwarded messages are not the current alert body.
            if (part.disposition.equals(Part.ATTACHMENT, true) || part.fileName != null) return
            when {
                part.isMimeType("multipart/*") -> {
                    val multi = part.content as? Multipart ?: return
                    for (i in 0 until minOf(multi.count, MAX_PARTS)) {
                        if (visited >= MAX_PARTS) break
                        read(multi.getBodyPart(i), depth + 1)
                    }
                }
                part.isMimeType("text/plain") || part.isMimeType("text/html") -> {
                    val target = if (part.isMimeType("text/html")) html else plain
                    if (target.length >= MAX_INPUT_CHARS) return
                    val charset = runCatching {
                        Charset.forName(ContentType(part.contentType).getParameter("charset") ?: "UTF-8")
                    }.getOrDefault(Charsets.UTF_8)
                    if (target.isNotEmpty()) target.append('\n')
                    part.inputStream.reader(charset).use { reader ->
                        val buffer = CharArray(4096)
                        while (target.length < MAX_INPUT_CHARS) {
                            val count = reader.read(buffer, 0, minOf(buffer.size, MAX_INPUT_CHARS - target.length))
                            if (count <= 0) break
                            target.append(buffer, 0, count)
                        }
                    }
                }
            }
        }
        read(mime, 0)
        return RawEmail(envelope, plain.toString().ifBlank { null }, html.toString().ifBlank { null }, pdf)
    }

    private fun flattenHtml(html: String): String {
        val doc = Jsoup.parse(html)
        doc.select("script, style, noscript, head, iframe, object, svg, footer, [hidden], [aria-hidden=true]").remove()
        doc.select("[style]").filter {
            it.attr("style").contains(Regex("(?i)(display\\s*:\\s*none|visibility\\s*:\\s*hidden)"))
        }.forEach { it.remove() }
        doc.select(".promo, .promotion, .banner, .advertisement, #promo, #advertisement").remove()
        val text = StringBuilder()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> text.append(node.wholeText)
                is Element -> {
                    val tag = node.normalName()
                    val boundary = (node.isBlock && tag != "td" && tag != "th") || tag == "br"
                    if (boundary) text.append('\n')
                    node.childNodes().forEach { walk(it) }
                    if (tag == "td" || tag == "th") text.append(" : ")
                    if (boundary) text.append('\n')
                }
            }
        }
        walk(doc.body())
        return cleanLines(text.toString())
    }

    private val footerStart = Regex(
        "(?i)^(?:this (?:is an? (?:automated|system[- ]generated)|e-?mail (?:is (?:confidential|intended)|and any attachments))|" +
            "please do not reply|do not reply to this|confidentiality (?:notice|disclaimer)|" +
            "never (?:share|disclose) (?:your )?(?:otp|pin|password)|" +
            "(?:we|(?:hdfc|icici|sbi)(?: bank)?) (?:will )?never ask|" +
            "to unsubscribe|unsubscribe(?:\\s|$)|click here to unsubscribe).*$",
    )
    private val promoLine = Regex("(?i)^(?:click here (?:to (?:apply|avail|shop)|for offers)|apply now|shop now|exclusive offers?)(?:\\b.*)$")

    private fun cleanLines(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')
        .lineSequence()
        .map { it.replace(Regex("[\\p{Z}\\t\\x0B\\x0C]+"), " ").replace(Regex("[\\p{Cc}&&[^\\n]]"), "").trim().trimEnd(':').trim() }
        .takeWhile { !footerStart.matches(it) }
        .filter { it.isNotBlank() && !promoLine.matches(it) }
        .joinToString("\n")

    private fun utf8Prefix(text: String, maxBytes: Int): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val point = text.codePointAt(end)
            val size = when { point <= 0x7f -> 1; point <= 0x7ff -> 2; point <= 0xffff -> 3; else -> 4 }
            if (bytes + size > maxBytes) break
            bytes += size
            end += Character.charCount(point)
        }
        return text.substring(0, end)
    }
}

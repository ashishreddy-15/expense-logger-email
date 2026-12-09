package dev.expenselogger.email.core.email.imap

import dev.expenselogger.email.core.contracts.*
import jakarta.mail.*
import jakarta.mail.internet.InternetAddress
import jakarta.mail.search.AndTerm
import jakarta.mail.search.ComparisonTerm
import jakarta.mail.search.ReceivedDateTerm
import org.eclipse.angus.mail.gimap.GmailFolder
import org.eclipse.angus.mail.gimap.GmailMessage
import org.eclipse.angus.mail.gimap.GmailRawSearchTerm
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPMessage
import org.eclipse.angus.mail.imap.IMAPStore
import java.util.Date
import java.util.Properties

/** TLS-only, read-only transport. No protocol debugging or credentials are logged. */
enum class MailboxStage { CONNECTING, SEARCHING, HEADERS, READING }
data class MailboxProgress(val stage: MailboxStage, val completed: Int = 0, val total: Int = 0)

class GmailImapConnector(private val onProgress: (MailboxProgress) -> Unit = {}) : EmailConnector {
    private fun <T> connected(account: EmailAccountConfig, password: String, block: (Store) -> T): T {
        onProgress(MailboxProgress(MailboxStage.CONNECTING))
        val protocol = if (account.useGmailExtensions) "gimaps" else "imaps"
        val props = Properties().apply {
            for (prefix in listOf("mail.imaps", "mail.gimaps")) {
                setProperty("$prefix.ssl.checkserveridentity", "true")
                setProperty("$prefix.peek", "true")
                // Use built-in App Password auth; Java SASL APIs are not available on Android.
                setProperty("$prefix.sasl.enable", "false")
                setProperty("$prefix.connectiontimeout", "15000")
                setProperty("$prefix.timeout", "60000")
                setProperty("$prefix.writetimeout", "15000")
            }
        }
        val store = Session.getInstance(props).getStore(protocol)
        try {
            store.connect(account.host, account.port, account.username, password)
            return block(store)
        } finally { if (store.isConnected) store.close() }
    }

    private fun <T> folder(account: EmailAccountConfig, password: String, block: (IMAPFolder) -> T): T =
        connected(account, password) { store ->
            val folder = store.getFolder(account.folder) as IMAPFolder
            try {
                folder.open(Folder.READ_ONLY)
                block(folder)
            } finally { if (folder.isOpen) folder.close(false) }
        }

    override fun testConnection(account: EmailAccountConfig, password: String): Result<Unit> =
        runCatching { folder(account, password) { Unit } }.recoverCatching {
            // Provider exceptions can contain account/server details; expose no raw diagnostics.
            throw MailboxConnectionException.sanitized(it)
        }

    override fun listFolders(account: EmailAccountConfig, password: String): List<String> =
        connected(account, password) { it.defaultFolder.list("*").map { f -> f.fullName } }

    private fun candidates(folder: IMAPFolder, since: Long): Array<Message> =
        folder.search(ReceivedDateTerm(ComparisonTerm.GE, Date(since)))

    private fun envelopes(folder: IMAPFolder, account: EmailAccountConfig, messages: Array<Message>): List<EmailEnvelope> {
        if (messages.isEmpty()) return emptyList()
        val gmail = account.useGmailExtensions &&
            folder is GmailFolder &&
            (folder.store as IMAPStore).hasCapability("X-GM-EXT-1")
        // Fetch envelopes, UIDs, bulk headers, and (on Gmail) X-GM-MSGID in batched chunks.
        val profile = FetchProfile().apply {
            add(FetchProfile.Item.ENVELOPE)
            add(UIDFolder.FetchProfileItem.UID)
            add("List-Unsubscribe")
            add("Precedence")
            if (gmail) add(GmailFolder.FetchProfileItem.MSGID)
        }
        onProgress(MailboxProgress(MailboxStage.HEADERS, total = messages.size))
        var loaded = 0
        messages.toList().chunked(FETCH_BATCH_SIZE).forEach { chunk ->
            folder.fetch(chunk.toTypedArray(), profile)
            loaded += chunk.size
            onProgress(MailboxProgress(MailboxStage.HEADERS, loaded, messages.size))
        }
        return messages.map { message ->
            val uid = folder.getUID(message)
            val gmailId = if (gmail && message is GmailMessage) {
                message.msgId.takeIf { it > 0L }
                    ?: throw MessagingException("Missing Gmail message identifier")
            } else null
            EmailEnvelope(
                id = stableId(account.id, folder.uidValidity, uid, gmailId),
                accountId = account.id, uid = uid, gmailMsgId = gmailId,
                messageIdHeader = (message as IMAPMessage).messageID,
                timeMillis = (message.receivedDate ?: message.sentDate)?.time ?: 0,
                fromRaw = message.from?.joinToString(", ").orEmpty(), subject = message.subject.orEmpty(),
                hasListUnsubscribe = message.getHeader("List-Unsubscribe") != null,
                precedence = message.getHeader("Precedence")?.firstOrNull(),
            )
        }
    }

    override fun discoverEnvelopes(account: EmailAccountConfig, password: String, sinceMillis: Long): List<EmailEnvelope> =
        folder(account, password) { f ->
            onProgress(MailboxProgress(MailboxStage.SEARCHING))
            envelopes(f, account, candidates(f, sinceMillis)).filter { it.timeMillis >= sinceMillis }
        }

    /** getUID() otherwise issues one network request per uncached search result. */
    internal fun newerMessages(f: IMAPFolder, matches: Array<Message>, lastUid: Long): Array<Message> {
        // Initial sync/reset needs every result; envelopes() will fetch their UIDs in bulk.
        if (lastUid <= 0 || matches.isEmpty()) return matches
        val profile = FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID) }
        matches.toList().chunked(FETCH_BATCH_SIZE).forEach { chunk -> f.fetch(chunk.toTypedArray(), profile) }
        return matches.filter { f.getUID(it) > lastUid }.toTypedArray()
    }

    override fun fetchAlerts(account: EmailAccountConfig, password: String, senderDomains: Set<String>, sinceMillis: Long, cursor: SyncCursor?): FetchResult {
        val domains = senderDomains.map { it.lowercase().trim().also { d ->
            require(d.matches(Regex("[a-z0-9]+(?:[.-][a-z0-9]+)*\\.[a-z]{2,}"))) { "Invalid sender domain" }
        } }.toSet()
        return folder(account, password) { f ->
            onProgress(MailboxProgress(MailboxStage.SEARCHING))
            val reset = cursor != null && cursor.uidValidity != f.uidValidity
            val lastUid = if (reset) 0 else cursor?.lastUid ?: 0
            val gmail = domains.isNotEmpty() &&
                account.useGmailExtensions &&
                f is GmailFolder &&
                (f.store as IMAPStore).hasCapability("X-GM-EXT-1")
            val rawMatches = if (gmail) {
                // X-GM-RAW is an optimization; always enforce exact sender domains locally too.
                runCatching {
                    val query = gmailDomainQuery(domains)
                    f.search(AndTerm(ReceivedDateTerm(ComparisonTerm.GE, Date(sinceMillis)), GmailRawSearchTerm(query)))
                }.getOrElse { candidates(f, sinceMillis) }
            } else {
                candidates(f, sinceMillis)
            }
            val messages = newerMessages(f, rawMatches, lastUid)
            val headers = envelopes(f, account, messages)
            val selected = messages.zip(headers).filter { (_, e) ->
                e.timeMillis >= sinceMillis && (domains.isEmpty() || allowedSender(e.fromRaw, domains))
            }
            onProgress(MailboxProgress(MailboxStage.READING, total = selected.size))
            val emails = selected.mapIndexed { index, (message, envelope) ->
                (message as IMAPMessage).setPeek(true)
                val plain = StringBuilder()
                val html = StringBuilder()
                var pdf = false
                fun read(part: Part) {
                    if (part.isMimeType("application/pdf")) { pdf = true; return }
                    if (part.disposition.equals(Part.ATTACHMENT, true)) return
                    when {
                        part.isMimeType("multipart/*") -> {
                            val multi = part.content as Multipart
                            for (i in 0 until multi.count) read(multi.getBodyPart(i))
                        }
                        part.isMimeType("text/plain") || part.isMimeType("text/html") -> {
                            val target = if (part.isMimeType("text/html")) html else plain
                            if (target.length < 16384) part.inputStream.bufferedReader(charset(part.contentType)).use {
                                val buffer = CharArray(16384 - target.length)
                                var count = it.read(buffer)
                                while (count > 0 && target.length < 16384) {
                                    target.append(buffer, 0, count)
                                    count = if (target.length < 16384) it.read(buffer, 0, 16384 - target.length) else -1
                                }
                            }
                        }
                    }
                }
                read(message)
                onProgress(MailboxProgress(MailboxStage.READING, index + 1, selected.size))
                RawEmail(envelope, plain.toString().ifEmpty { null }, html.toString().ifEmpty { null }, pdf)
            }
            FetchResult(emails, SyncCursor(f.uidValidity, maxOf(lastUid, headers.maxOfOrNull { it.uid } ?: 0), System.currentTimeMillis()), reset)
        }
    }

    private fun charset(type: String) = runCatching {
        java.nio.charset.Charset.forName(jakarta.mail.internet.ContentType(type).getParameter("charset") ?: "UTF-8")
    }.getOrDefault(Charsets.UTF_8)

    companion object {
        private const val FETCH_BATCH_SIZE = 250

        internal fun stableId(account: String, validity: Long, uid: Long, gmail: Long?) =
            if (gmail != null) "gmail:$account:$gmail" else "imap:$account:$validity:$uid"

        internal fun gmailDomainQuery(domains: Set<String>): String =
            domains.sorted().joinToString(" OR ", "(", ")") { "from:$it" }

        internal fun allowedSender(from: String, domains: Set<String>): Boolean = runCatching {
            val addresses = InternetAddress.parse(from, true)
            addresses.size == 1 && addresses.single().address.substringAfterLast('@').lowercase() in domains
        }.getOrDefault(false)
    }
}

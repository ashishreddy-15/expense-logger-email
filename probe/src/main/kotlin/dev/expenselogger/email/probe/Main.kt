package dev.expenselogger.email.probe

import dev.expenselogger.email.core.contracts.*
import dev.expenselogger.email.core.email.imap.GmailImapConnector
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

private const val HELP = """Expense email probe
  discover --username USER [--days 60] [--host imap.gmail.com] [--folder INBOX]
  fetch --username USER --domains hdfcbank.net,icicibank.com [--days 60]
  export-csv --username USER --domains DOMAIN,... --output FILE.csv
  anonymize --input FILE.txt --output FILE.txt
Network commands use EXPENSE_IMAP_PASSWORD or a hidden console prompt.
Optional: --account ID --port 993 --gmail false
fetch prints counts only. CSV contains message IDs, dates and sender domains (email coverage,
not parsed transactions). Empty --domains is permitted only with an explicit non-INBOX folder.
anonymize conservatively replaces unknown words and all numbers; inspect fixtures before use.
"""

fun main(args: Array<String>) {
    val status = runProbe(args)
    if (status != 0) kotlin.system.exitProcess(status)
}

fun runProbe(
    args: Array<String>,
    connector: EmailConnector = GmailImapConnector(),
    environment: (String) -> String? = System::getenv,
    out: PrintStream = System.out,
    err: PrintStream = System.err,
): Int {
    try {
        if (args.isEmpty() || args.singleOrNull() in setOf("help", "--help")) { out.print(HELP); return 0 }
        val command = args.first()
        require(command in setOf("discover", "fetch", "export-csv", "anonymize"))
        require((args.size - 1) % 2 == 0)
        val options = args.drop(1).toList().chunked(2).associate { pair ->
            require(pair[0].startsWith("--")); pair[0].removePrefix("--") to pair[1]
        }
        require(options.size == (args.size - 1) / 2)
        require(options.keys.all { it in setOf("username", "days", "host", "folder", "domains", "output", "input", "account", "port", "gmail") })
        if (command == "anonymize") {
            val input = Path.of(options.getValue("input"))
            val output = Path.of(options.getValue("output"))
            require(input.toAbsolutePath().normalize() != output.toAbsolutePath().normalize())
            if (Files.exists(output)) throw java.nio.file.FileAlreadyExistsException(output.toString())
            output.toAbsolutePath().parent?.let { Files.createDirectories(it) }
            Files.writeString(output, anonymize(Files.readString(input)), java.nio.file.StandardOpenOption.CREATE_NEW)
            out.println("Wrote anonymized text. Review it before adding a fixture.")
            return 0
        }
        val account = EmailAccountConfig(
            id = options["account"] ?: "probe", label = "Probe", username = options.getValue("username"),
            host = options["host"] ?: "imap.gmail.com", port = options["port"]?.toInt() ?: 993,
            folder = options["folder"] ?: "INBOX", useGmailExtensions = options["gmail"]?.toBooleanStrict() ?: true,
        )
        val days = (options["days"] ?: "60").toLong().also { require(it in 1..3650) }
        val since = System.currentTimeMillis() - days * 86_400_000L
        val domains = options["domains"].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toSet()
        if (command != "discover") require(domains.isNotEmpty() || (options.containsKey("folder") && !account.folder.equals("INBOX", true)))
        val output = if (command == "export-csv") Path.of(options.getValue("output")) else null
        if (output != null && Files.exists(output)) throw java.nio.file.FileAlreadyExistsException(output.toString())
        val rawPassword = environment("EXPENSE_IMAP_PASSWORD") ?: run {
            val chars = System.console()?.readPassword("IMAP App Password: ") ?: error("No password source")
            try { String(chars) } finally { chars.fill('\u0000') }
        }
        // Google displays App Passwords in 4-char space-separated groups; normalize for Gmail IMAP.
        val password = if (account.host.equals("imap.gmail.com", true)) rawPassword.replace(" ", "") else rawPassword
        require(password.isNotBlank())
        if (command == "discover") {
            val envelopes = connector.discoverEnvelopes(account, password, since)
            // Do not print subjects or complete sender addresses.
            envelopes.groupingBy { senderDomain(it.fromRaw) }.eachCount().toSortedMap().forEach { (domain, count) ->
                out.println("$domain,$count")
            }
        } else {
            val result = connector.fetchAlerts(account, password, domains, since)
            if (output != null) {
                output.toAbsolutePath().parent?.let { Files.createDirectories(it) }
                Files.newBufferedWriter(output, java.nio.file.StandardOpenOption.CREATE_NEW).use { writer ->
                    writer.appendLine("message_id,time_utc,sender_domain,has_pdf")
                    result.emails.forEach { email ->
                        writer.appendLine(listOf(email.envelope.id, Instant.ofEpochMilli(email.envelope.timeMillis).toString(), senderDomain(email.envelope.fromRaw), email.hasPdfAttachment.toString()).joinToString(",", transform = ::csvCell))
                    }
                }
            }
            out.println("Fetched ${result.emails.size} alert emails; mailbox opened read-only.")
        }
        return 0
    } catch (e: Exception) {
        // Never expose provider error text, argument values, credentials, or message text; print only a fixed category.
        err.println("Probe failed (${classifyError(e)}). Run help for usage.")
        return 1
    }
}

internal fun classifyError(e: Throwable): String {
    val chain = generateSequence(e) { it.cause }.toList()
    return when {
        chain.any { it.javaClass.simpleName == "AuthenticationFailedException" } ->
            "authentication failed — check username, App Password, and Gmail IMAP access"
        chain.any { it.javaClass.simpleName == "FolderNotFoundException" } ->
            "mailbox folder not found"
        chain.any { it is java.net.SocketTimeoutException } ->
            "connection timed out"
        chain.any { it is java.net.UnknownHostException || it is java.net.ConnectException || it is javax.net.ssl.SSLException } ->
            "network or TLS connection error"
        chain.any { it.javaClass.name.startsWith("jakarta.mail.") } ->
            "IMAP protocol error"
        chain.any { it is java.nio.file.FileAlreadyExistsException } ->
            "output file already exists"
        chain.any { it is java.io.IOException } ->
            "file read/write error"
        e is IllegalStateException ->
            "missing EXPENSE_IMAP_PASSWORD"
        else ->
            "invalid options or arguments"
    }
}

internal fun senderDomain(from: String): String =
    Regex("@([A-Za-z0-9.-]+)").find(from)?.groupValues?.get(1)?.lowercase() ?: "unknown"

internal fun csvCell(value: String): String {
    val safe = if (value.startsWith('=') || value.startsWith('+') || value.startsWith('-') || value.startsWith('@')) "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}

/** Fail closed: only fixed financial vocabulary survives; personal identifiers never pass through. */
internal fun anonymize(text: String): String {
    val vocabulary = setOf("debited", "credited", "paid", "spent", "received", "payment", "transaction", "account", "card", "bank", "inr", "rs", "upi", "utr", "reference", "ref", "balance", "available", "on", "at", "to", "from", "your", "for", "with", "is", "was", "has", "been", "of", "and", "the", "amount", "total", "due", "minimum", "statement", "period", "hdfc", "icici", "sbi")
    val withoutIdentifiers = text.replace(Regex("https?://\\S+|[\\w.+-]+@[\\w.-]+", RegexOption.IGNORE_CASE), "REDACTED")
    return Regex("[\\p{L}\\p{N}_]+|[^\\p{L}\\p{N}_\\s.,:;!?()/-]").replace(withoutIdentifiers) { match ->
        val token = match.value
        when {
            token.lowercase() in vocabulary -> token
            token.all(Char::isDigit) -> "0".repeat(token.length.coerceAtMost(16))
            else -> "REDACTED"
        }
    }
}

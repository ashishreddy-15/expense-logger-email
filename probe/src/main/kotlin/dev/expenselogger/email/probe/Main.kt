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
        val password = environment("EXPENSE_IMAP_PASSWORD") ?: run {
            val chars = System.console()?.readPassword("IMAP App Password: ") ?: error("No password source")
            try { String(chars) } finally { chars.fill('\u0000') }
        }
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
    } catch (_: Exception) {
        // Never expose provider errors, argument values, credentials or message text.
        err.println("Probe failed. Check options, credentials, connection and file paths. Run help for usage.")
        return 1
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

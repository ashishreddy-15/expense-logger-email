package dev.expenselogger.email.core.parser.email

/** Only transaction-local evidence may name a payee. Preserve email line boundaries. */
internal object EmailPayee {
    private const val LABEL = "(?:merchant(?: name)?|payee(?: name)?|beneficiary(?: name)?|recipient(?: name)?|payer name|paid to|received from)"
    private val labelled = Regex("(?i)^$LABEL\\s*[:|]\\s*(.+)$")
    private val labelOnly = Regex("(?i)^$LABEL\\s*[:|]?$")
    private val standaloneParty = Regex("(?i)^(?:paid to|sent to|received from)\\s+(.+)$")
    private val nextField = Regex("(?i)\\s+[:|]\\s*(?:amount|transaction|account|card|date|time|reference|rrn|utr|balance)\\b.*$")
    private val footer = Regex("(?i)\\b(?:if you|if this|for assistance|for queries|for help|for more|for further|please|contact us|customer care|customer support|we are|we remain|need help|important note|what you can do|to report|to block|to know|to view|do not|never|regards|thank you)\\b")
    private val verb = Regex("(?i)\\b(?:debited|spent|paid|sent|charged|purchased|credited|received|refunded|reversed|transferred)\\b")
    private val money = Regex("(?i)(?:INR|Rs\\.?|₹)\\s*[0-9][0-9,.]*")
    private val direction = Regex("(?i)\\b(?:credited|received|refunded|reversed)\\b")
    private val sentenceBoundary = Regex("[.!?]\\s+\\p{L}")
    private val toParty = Regex("(?i)\\b(?:at|paid to|sent to|transferred to|to vpa|to)\\s+")
    private val fromParty = Regex("(?i)\\b(?:from|by)\\s+(?:vpa\\s+)?")
    private val end = Regex("(?i)\\s+(?:on|via|using|through|reference|ref(?:no)?\\.?|rrn|utr|upi ref|txn|avl|available|balance|bal\\.?|from (?:your |a/c|account))\\b|[;\\r\\n]|\\.\\s+(?=(?:Your|The|This|For|Dear|SIP|UPI|INR|Rs|Available|Avl|Balance)\\b)")
    private val invalid = Regex("(?i)\\b(?:please|contact|support|helpline|click|visit|http|www|details|regards|transaction|successfully)\\b|(?:^|\\s)(?:a/c|account|card)\\s*(?:number|no\\.?|ending|[X*0-9])|^(?:your|you|us|bank|INR|amount|date|time|reference|rrn|utr|balance)\\b")

    private fun clean(value: String): String? {
        val name = nextField.replace(value, "").trim().replace(Regex("(?i)^VPA\\s+"), "")
            .trimEnd(':', '|', '.', ';').trim()
        return name.takeIf { it.length in 2..100 && it.any(Char::isLetter) && !invalid.containsMatchIn(it) }
    }

    fun extract(body: String, subject: String): String? {
        val lines = body.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        // Explicit field labels beat narrative guesses, including text/plain labels on separate lines.
        for ((i, line) in lines.withIndex()) {
            val value = labelled.matchEntire(line)?.groupValues?.get(1)
                ?: standaloneParty.matchEntire(line)?.groupValues?.get(1)
                ?: if (labelOnly.matches(line)) lines.getOrNull(i + 1) else null
            if (value != null) clean(value)?.let { return it }
        }
        for (original in lines + subject) {
            val line = footer.find(original)?.range?.first?.let { original.take(it) } ?: original
            val v = verb.find(line)
            val m = money.find(line)
            if (m == null) continue
            val anchor = minOf(v?.range?.first ?: m.range.first, m.range.first)
            val clause = line.substring(anchor)
            val patterns = if (direction.containsMatchIn(clause) || (v == null && direction.containsMatchIn(subject))) fromParty else toParty
            for (match in patterns.findAll(clause)) {
                // Never reach into a later sentence just because this line once mentioned money.
                val before = money.replace(clause.substring(0, match.range.first), "")
                if (sentenceBoundary.containsMatchIn(before)) continue
                val candidate = clause.substring(match.range.last + 1).split(end, limit = 2).first()
                clean(candidate)?.let { return it }
            }
        }
        return null
    }
}

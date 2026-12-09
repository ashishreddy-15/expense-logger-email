package dev.expenselogger.email.core.parser

/** Generic identifier typing and evidence priority, independent of bank or UPI provider names. */
internal object AccountIdentifiers {
    private val labelled = Regex(
        """\b(?:a/?c|acct|account|card|ac)\b\.?\s*(?:no\.?|number)?\s*(?:\(\s*)?(?:ending\s*(?:with|in)?)?\s*[:\-]?\s*[xX*#.]*\s*([0-9]{3,6})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val masked = Regex("""[xX*]{2,}([0-9]{3,6})\b""")
    // Classify whole address tokens before looking for numeric suffixes inside them.
    // The handle may be masked or numeric; the provider after @ is deliberately unrestricted.
    private val address = Regex("""[^\s<>()]+@[^\s<>()]+""")

    fun find(body: String): List<String> {
        val addresses = address.findAll(body).map { it.range }.toList()
        fun isAccount(match: MatchResult): Boolean {
            val digits = match.groups[1]!!.range
            return addresses.none { it.first <= digits.last && digits.first <= it.last }
        }
        // Explicit card/account context beats a bare masked number even if the latter came first.
        return (labelled.findAll(body).filter(::isAccount) + masked.findAll(body).filter(::isAccount))
            .map { it.groupValues[1] }.distinct().toList()
    }
}

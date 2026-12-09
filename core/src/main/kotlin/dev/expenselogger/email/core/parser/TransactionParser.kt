package dev.expenselogger.email.core.parser

/** What a message means for your spending. */
enum class TxnKind {
    /** Money left one of your accounts/cards: counts as spending. */
    DEBIT,
    /** Money came in (salary, someone paid you). */
    CREDIT,
    /** Money came back for an earlier spend: reduces spending. */
    REFUND,
    /** Paying a credit-card bill: NOT spending (the card spends were already counted). */
    CARD_BILL_PAYMENT,
    /** Between two of your own accounts: NOT spending. */
    SELF_TRANSFER,
    /**
     * Money put into savings or investments (SIP, mutual fund, stocks, FD/RD, PPF, NPS): NOT
     * spending, tracked as saved. With outflow = false it's a withdrawal (redemption).
     */
    INVESTMENT,
}

enum class IgnoreReason(val label: String) {
    BULK_OR_PROMO("Bulk or promotional email"),
    NOT_BANK_SENDER("Sender not in allowed list"),
    STATEMENT("Monthly statement or bill summary"),
    OTP("OTP / verification code"),
    REMINDER_OR_REQUEST("Reminder, due notice or payment request"),
    FAILED("Failed / declined"),
    MARKETING("Offer / marketing"),
    NO_AMOUNT("No amount found"),
    NO_DIRECTION("Amount but no debit/credit verb"),
    NOT_MY_ACCOUNT("Account not in your list"),
    YOU_MARKED_NOT_PAYMENT("You marked: not a payment"),
    LIKE_ONE_YOU_IGNORED("Like a message you ignored"),
    DUPLICATE("Duplicate of another message"),
    INVESTMENT_CONFIRMATION("Investment confirmation (the bank alert counts it)"),
}

sealed interface ParseResult {
    data class Transaction(
        val kind: TxnKind,
        val amount: Double,
        /** True if money left the account/card named in [account]. */
        val outflow: Boolean,
        /** Masked account/card digits as written in the message, e.g. "1234". */
        val account: String?,
        val counterparty: String?,
        /** Bank balance after the transaction, if the message states it. */
        val balance: Double?,
        /** Card available limit after the transaction, if stated. */
        val availableLimit: Double?,
        val reference: String?,
        val upiLite: Boolean,
    ) : ParseResult

    data class Ignored(val reason: IgnoreReason) : ParseResult
}

data class ParserConfig(
    /** Allowed sender domains (e.g. "hdfcbank.net", "icicibank.com"). Empty = accept any domain in content-only mode. */
    val allowedDomains: Set<String> = emptySet(),
    /** Last digits of your own accounts and cards. Empty = accept every account. */
    val myAccounts: Set<String> = emptySet(),
    /**
     * Payees that are really you: your name as banks print it, your UPI IDs, or any payee
     * you marked as "own transfer" in the app. Money sent to them is not spending.
     */
    val selfPayees: Set<String> = emptySet(),
    /** Payees you said are savings or investments ("always for this payee"). Stored normalised. */
    val savingPayees: Set<String> = emptySet(),
)

object TransactionParser {
    private val I = setOf(RegexOption.IGNORE_CASE)

    private const val NUM = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private val currencyAmount = Regex("""(?:rs\.?|inr|₹)\s*:?\s*$NUM""", I)
    private val verbAmount = Regex(
        """\b(?:debited|credited|deducted|withdrawn|spent|paid|sent|received|reversed|refunded)\s+(?:by|for|with|of)?\s*(?:rs\.?|inr|₹)?\s*$NUM""",
        I,
    )
    private val amountBlockers = Regex("""(?:bal|balance|lmt|limit|avl|avbl|available|due)[\s.:-]*$""", I)

    private val balance = Regex("""\bbal(?:ance)?\b[^0-9\-]{0,20}?(-?[0-9][0-9,]*(?:\.[0-9]{1,2})?)""", I)
    private val limit = Regex("""\b(?:lmt|limit)\b[^0-9]{0,20}?$NUM""", I)

    private val accountTagged = Regex(
        """\b(?:a/?c|acct|account|card|ac)\b\.?\s*(?:no\.?|number)?\s*(?:\(\s*)?(?:ending\s*(?:with|in)?)?\s*[:\-]?\s*[xX*#.]*\s*([0-9]{3,6})\b""",
        I,
    )
    private val accountMasked = Regex("""[xX*]{2,}([0-9]{3,6})\b""")

    // An OTP keyword with no completed-transaction verb. Real alerts that say "never share
    // your OTP" also say "debited"/"spent", so they are not caught here.
    private val otpWord = Regex("""\b(?:otp|one[- ]time password|verification code|passcode)\b""", I)
    private val hardFuture = Regex(
        // Future tense: "will be deducted from your A/C on 05/DEC", "AutoPay Alert! ... Ignore if paid".
        """\b(?:will|to|would|shall) be (?:auto[- ]?)?(?:debited|deducted|charged|paid|processed|presented)\b|pre-?debit|upcoming (?:payment|debit|emi)|has requested (?:money|payment|rs|inr|₹)|collect request|requested money|is requesting|\bauto-?pay alert\b|\bignore if (?:already )?paid\b""",
        I,
    )
    private val softDue = Regex(
        """\bis due\b|\bdue (?:on|date|by)\b|(?:amt|amount) due|\bmin(?:imum)?\.? due|\bstatement\b|\breminder\b|mandate (?:is )?(?:created|registered|set ?up)|\bscheduled (?:for|on)\b|\bstanding instruction\b""",
        I,
    )
    private val failed = Regex(
        """\b(?:failed|declined|unsuccessful|rejected|could not be (?:processed|completed)|not been processed|insufficient (?:funds|balance|bal))\b""",
        I,
    )
    private val marketing = Regex(
        """\b(?:offers?|cashback up to|pre-?approved|eligible|apply now|click here|congratulations|coupons?|discount|limited period|hurry|upgrade|instant loan|get up to|avail now|exclusive)\b""",
        I,
    )
    private val strongPastVerb = Regex(
        """\b(?:debited|credited|spent|withdrawn|deducted|reversed|refunded)\b""",
        I,
    )
    private val debitVerb = Regex(
        """\b(?:debited|spent|paid|sent|withdrawn|withdrawal|purchase[d]?|deducted|charged|dr\b\.?|txn of|txn\s*(?:rs\.?|inr|₹)|transaction of|money transfer|transferred to|trf to)""",
        I,
    )
    private val creditVerb = Regex(
        """\b(?:credited|received|deposited|cr\b\.?|refund(?:ed)?|reversed|reversal)""",
        I,
    )
    private val reversal = Regex("""\b(?:refunded|reversed|reversal|refund of)\b""", I)
    private val refundWord = Regex("""\b(?:refund(?:ed)?|reversed|reversal|cashback)\b""", I)
    private val cardBillPaid = Regex(
        """(?:payment|pymt)[^.]{0,40}(?:received|credited|successful)[^.]{0,60}\bcard\b|\breceived\b[^.]{0,40}\b(?:payment|pymt)\b[^.]{0,40}\bcard\b|towards (?:your )?[^.]{0,30}credit card|\bcard\b[^.]{0,30}\b(?:payment|pymt)\b[^.]{0,20}\breceived""",
        I,
    )
    // "Credit Card 8606 bill" / "credit card XX8606 payment": a masked card number may sit in between.
    private val cardBillDebit = Regex(
        """credit ?card(?:\s+(?:no\.?\s*)?[xX*#.]*[0-9]{2,6})?\s+(?:bill|payment|dues)|\bcc ?(?:bill|payment)\b|card bill""",
        I,
    )
    private val selfKeyword = Regex(
        """\bto self\b|\bself[- ]?(?:transfer|trf|a/?c|account)\b|\bown (?:a/?c|acct|account)\b|\bwithin your (?:own )?accounts?\b""",
        I,
    )
    // Units-allotted notes from fund houses/registrars. The bank debit already counted the money.
    private val unitsConfirmation = Regex(
        """\bunits?\s+(?:have been\s+|has been\s+|are\s+|is\s+)?(?:allotted|allocated|credited)\b|\ballotment of units?\b|\bunits?\b[^.]{0,80}\bNAV\b|\bNAV\b[^.]{0,80}\bunits?\b""",
        I,
    )

    // Savings and investments, decided by WHO was paid or explicit keywords. NACH/ACH/mandate
    // alone is NOT enough: loan EMIs, insurance premiums and bills are collected the same way.
    private const val FUND_HOUSE =
        """(?:SBI|HDFC|ICICI PRU(?:DENTIAL)?|AXIS|NIPPON(?: INDIA)?|KOTAK|UTI|QUANT|ABSL|ADITYA BIRLA(?: SUN LIFE)?|DSP|TATA|FRANKLIN(?: TEMPLETON)?|INVESCO|HSBC|CANARA ROBECO|EDELWEISS|SUNDARAM|BANDHAN|MOTILAL OSWAL|MIRAE ASSET|PARAG PARIKH|PPFAS)"""
    private val investment = Regex(
        listOf(
            // Clearing corporations and registrars ("BSE LIMITED", "BSELTD", "BSE STAR MF").
            """\bICCL\b|\bINDIAN CLEARING CORP""",
            """\bBSE(?:LTD|\b)""",
            """\bNSE ?CLEARING\b|\bNSCCL\b|\bNSE MF\b""",
            """\bCAMS\b|\bKFIN\w*|\bKARVY\b""",
            // Brokers and apps. Zerodha also appears inside UPI IDs ("zerodhabroking@...").
            """\bZERODHA""",
            """\b(?:GROWW|NEXTBILLION|UPSTOX|RKSV|KUVERA|PAYTM ?MONEY|ANGEL (?:ONE|BROKING)|INDMONEY|RAISE SECURITIES|ET ?MONEY)\b""",
            // Fund houses ("HDFC Bank" is not one, so the name must be followed by MF/AMC).
            """\b$FUND_HOUSE\s+(?:MUTUAL FUND|MF|AMC)\b""",
            """\b(?:MIRAE ASSET|PARAG PARIKH|PPFAS)\b""",
            """\bMUTUAL FUNDS?\b|\bMF\b|\bASSET MANAGEMENT\b""",
            // Keywords.
            // Not bare "DHAN" (the broker) or "PRAN" (the NPS account): both are common names.
            """\bSIP\b|\bPPF\b|\bNPS(?: TRUST)?\b|\bSUKANYA\b|\bSSY\b""",
            """\bRD\s+instal+ment\b|\brecurring deposit\b""",
            // Opening an FD is money put away; a plain "FD interest" credit is not matched.
            """\b(?:FD|fixed deposit|term deposit)\b[^.]{0,40}\b(?:opened|booked|created|booking)\b|\b(?:opened|booked|created)\b[^.]{0,20}\b(?:FD|fixed deposit)\b""",
        ).joinToString("|"),
        I,
    )
    private val upiLite = Regex("""\bupi ?lite\b""", I)
    private val reference = Regex(
        """(?:\bref(?:erence)?\.?\s*(?:no\.?|number|id)?|\brefno|\brrn|\butr|\bupi(?:\s*ref)?|\btxn\s*(?:id|no))[\s.:#/-]*([0-9]{6,})""",
        I,
    )

    private const val PARTY = """([A-Za-z0-9][\w&'.\-*/@ ]{1,40}?)"""
    private const val END = """\s*(?:\bon\b|\bvia\b|\bby\b|\busing\b|\bref|\bupi\b|\brefno|\btxn|\bavl|\bfrom\b|[.,;(]|$)"""
    private val debitParties = listOf(
        // "At *1234@okbank": masked UPI IDs start with '*'.
        Regex("""\bat\s+(\*?[A-Za-z0-9][\w&'.\-*/@ ]{1,40}?)$END""", I),
        Regex("""\b(?:trf to|transfer(?:red)? to|paid to|sent to|to vpa|to)\s+$PARTY$END""", I),
        Regex(""";\s*$PARTY\s+credited""", I),
        Regex("""\binfo[:\s]+([^.]{2,40})""", I),
    )
    private val creditParties = listOf(
        Regex("""\b(?:from|by)\s+(?:vpa\s+)?$PARTY$END""", I),
        Regex("""\binfo[:\s]+([^.]{2,40})""", I),
    )
    private val notAParty = Regex(
        """^(?:na|n/a|your|you|a/?c|acct|account|the|block|hdfc bank a/?c|.*\b(?:a/?c|acct|account)\b.*|\d{10}|call.*|sms.*)$""",
        I,
    )

    /** Content-only parsing using [ParserConfig]. */
    fun parseContent(rawBody: String, config: ParserConfig): ParseResult =
        parseContent(rawBody, config.myAccounts, config.selfPayees, config.savingPayees)

    /** Content-only parsing; used for normalized email text and optional UPI notifications. */
    fun parseContent(
        rawBody: String,
        myAccounts: Set<String> = emptySet(),
        selfPayees: Set<String> = emptySet(),
        savingPayees: Set<String> = emptySet(),
    ): ParseResult = parseContentInternal(rawBody, myAccounts, selfPayees, savingPayees, null, true)

    /** An email adapter supplies an evidence-backed payee; explicit null disables whole-body guessing. */
    fun parseContent(rawBody: String, config: ParserConfig, counterparty: String?): ParseResult =
        parseContentInternal(rawBody, config.myAccounts, config.selfPayees, config.savingPayees, counterparty, false)

    private fun parseContentInternal(
        rawBody: String,
        myAccounts: Set<String>,
        selfPayees: Set<String>,
        savingPayees: Set<String>,
        suppliedCounterparty: String?,
        inferCounterparty: Boolean,
    ): ParseResult {
        val body = rawBody.replace(Regex("""\s+"""), " ").trim()

        if (unitsConfirmation.containsMatchIn(body)) {
            return ParseResult.Ignored(IgnoreReason.INVESTMENT_CONFIRMATION)
        }

        val hasPastVerb = strongPastVerb.containsMatchIn(body)
        if (otpWord.containsMatchIn(body) && !hasPastVerb) return ParseResult.Ignored(IgnoreReason.OTP)
        if (hardFuture.containsMatchIn(body)) return ParseResult.Ignored(IgnoreReason.REMINDER_OR_REQUEST)
        if (!hasPastVerb && softDue.containsMatchIn(body)) return ParseResult.Ignored(IgnoreReason.REMINDER_OR_REQUEST)
        val isReversal = reversal.containsMatchIn(body)
        if (failed.containsMatchIn(body) && !isReversal && !Regex("""\bcredited\b""", I).containsMatchIn(body)) {
            return ParseResult.Ignored(IgnoreReason.FAILED)
        }
        if (!hasPastVerb && marketing.containsMatchIn(body)) return ParseResult.Ignored(IgnoreReason.MARKETING)

        val amount = findAmount(body) ?: return ParseResult.Ignored(IgnoreReason.NO_AMOUNT)

        val accounts = findAccounts(body)
        val account = when {
            myAccounts.isEmpty() -> accounts.firstOrNull()
            else -> accounts.firstOrNull { a -> myAccounts.any { matchesAccount(it, a) } }
        }
        if (myAccounts.isNotEmpty() && account == null) {
            return ParseResult.Ignored(IgnoreReason.NOT_MY_ACCOUNT)
        }

        val billPaidToCard = cardBillPaid.containsMatchIn(body)
        val rawDirection = if (billPaidToCard || isReversal) TxnKind.CREDIT
        else direction(body) ?: return ParseResult.Ignored(IgnoreReason.NO_DIRECTION)
        val kind = (if (billPaidToCard) TxnKind.CARD_BILL_PAYMENT else rawDirection).let { k ->
            val ownCount = accounts.map { a -> myAccounts.firstOrNull { matchesAccount(it, a) } }
                .filterNotNull().distinct().size
            when {
                k == TxnKind.DEBIT && cardBillDebit.containsMatchIn(body) -> TxnKind.CARD_BILL_PAYMENT
                (k == TxnKind.DEBIT || k == TxnKind.CREDIT) && ownCount >= 2 -> TxnKind.SELF_TRANSFER
                k == TxnKind.CREDIT && refundWord.containsMatchIn(body) -> TxnKind.REFUND
                else -> k
            }
        }

        val parties = if (kind == TxnKind.CREDIT || kind == TxnKind.REFUND) creditParties else debitParties
        val counterparty = if (inferCounterparty) findParty(body, parties) else suppliedCounterparty
        val toSelf = (kind == TxnKind.DEBIT || kind == TxnKind.CREDIT) &&
            (selfKeyword.containsMatchIn(body) || isSelfPayee(counterparty, body, selfPayees))
        val finalKind = if (toSelf) TxnKind.SELF_TRANSFER else kind
        // Own transfer wins: an RD/FD between your own accounts stays SELF_TRANSFER. Card bills
        // and refunds are never investments.
        val isInvestment = (finalKind == TxnKind.DEBIT || finalKind == TxnKind.CREDIT) &&
            (investment.containsMatchIn(body) || isSavingPayee(counterparty, body, savingPayees))
        return ParseResult.Transaction(
            kind = if (isInvestment) TxnKind.INVESTMENT else finalKind,
            amount = amount,
            outflow = rawDirection == TxnKind.DEBIT,
            account = account,
            counterparty = counterparty,
            balance = balance.find(body)?.groupValues?.get(1)?.toMoney(),
            availableLimit = limit.find(body)?.groupValues?.get(1)?.toMoney(),
            reference = reference.find(body)?.groupValues?.get(1),
            upiLite = upiLite.containsMatchIn(body),
        )
    }

    /** Normalised form used to store and compare payees: "  Ashish  R. " -> "ashish r." */
    fun normalizePayee(p: String): String = p.trim().replace(Regex("""\s+"""), " ").lowercase()

    /**
     * Exact match on the payee (so marking "RAHUL K" never catches "RAHUL K STORES"),
     * or a UPI ID (contains '@') appearing anywhere in the message.
     */
    private fun isSelfPayee(counterparty: String?, body: String, selfPayees: Set<String>): Boolean =
        payeeInSet(counterparty, body, selfPayees)

    /** Same exact-payee / UPI-ID rule, for payees you marked as savings or investments. */
    private fun isSavingPayee(counterparty: String?, body: String, savingPayees: Set<String>): Boolean =
        payeeInSet(counterparty, body, savingPayees)

    private fun payeeInSet(counterparty: String?, body: String, payees: Set<String>): Boolean {
        if (payees.isEmpty()) return false
        val cp = counterparty?.let(::normalizePayee)
        val lowerBody = body.lowercase()
        return payees.any { raw ->
            val p = normalizePayee(raw)
            p.isNotEmpty() && (p == cp || ('@' in p && p in lowerBody))
        }
    }

    /** "123" written in an alert matches a configured "0123", and vice versa. */
    fun matchesAccount(configured: String, mentioned: String): Boolean =
        configured.isNotEmpty() && mentioned.isNotEmpty() &&
            (configured.endsWith(mentioned) || mentioned.endsWith(configured))

    private fun findAmount(body: String): Double? {
        val candidates = (currencyAmount.findAll(body) + verbAmount.findAll(body))
            .map { it.groups[1]!! }
            .filter { g ->
                val before = body.substring(maxOf(0, g.range.first - 25), g.range.first)
                // Skip the number if it's a balance/limit, i.e. the text just before it ends in "Bal Rs".
                !amountBlockers.containsMatchIn(before.replace(Regex("""(?:rs\.?|inr|₹)\s*:?\s*$""", I), ""))
            }
            .sortedBy { it.range.first }
        return candidates.firstNotNullOfOrNull { it.value.toMoney()?.takeIf { v -> v > 0 } }
    }

    private fun findAccounts(body: String): List<String> =
        (accountTagged.findAll(body) + accountMasked.findAll(body))
            .sortedBy { it.range.first }
            .map { it.groupValues[1] }
            .distinct()
            .toList()

    private fun direction(body: String): TxnKind? {
        val d = debitVerb.find(body)?.range?.first
        val c = creditVerb.find(body)?.range?.first
        return when {
            d == null && c == null -> null
            c == null -> TxnKind.DEBIT
            d == null -> TxnKind.CREDIT
            d < c -> TxnKind.DEBIT
            else -> TxnKind.CREDIT
        }
    }

    private fun findParty(body: String, patterns: List<Regex>): String? {
        for (p in patterns) {
            for (m in p.findAll(body)) {
                val v = m.groupValues[1].trim().trimEnd('.', '-', '/')
                if (v.length >= 2 && !notAParty.matches(v)) return v
            }
        }
        return null
    }

    private fun String.toMoney(): Double? = replace(",", "").toDoubleOrNull()
}

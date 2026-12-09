package dev.expenselogger.email.core.email.sender

import dev.expenselogger.email.core.contracts.EmailEnvelope
import dev.expenselogger.email.core.contracts.EmailSenderInfo
import dev.expenselogger.email.core.contracts.EmailSenderTier
import jakarta.mail.internet.InternetAddress
import java.util.Locale

/** Gate 1 sender rules. Classification is routing, not proof of sender authentication. */
object EmailSender {
    private val banks = setOf(
        "hdfcbank.bank.in", "hdfc.bank.in", "hdfcbank.net", "hdfcbank.com",
        "icici.bank.in", "customer.icici.bank.in", "custcomm.icici.bank.in", "icicibank.com",
        "sbicard.com", "alerts.sbi.bank.in", "alerts.sbi.co.in", "sbi.co.in",
    )
    private val upi = setOf("amazonpay.in", "info.paytm.com", "paytm.com", "cred.club", "phonepe.com")
    private val googlePay = setOf("googlepay-noreply@google.com", "payments-noreply@google.com")
    private val investments = setOf(
        "groww.in", "reportsmailer.zerodha.net", "mailer.zerodha.com", "zerodha.com",
        "kfintech.com", "camsonline.com", "comm.icicipruamc.com", "update.hdfcsky.com", "update.hdfcsky.in",
    )
    private val promoLabels = setOf("mailers", "offers", "communications", "digest", "promo", "newsletter", "marketing")
    private val ignoredDomains = setOf("mycardshdfcbank.co", "amazon.in", "amazonmusic.com")

    fun classify(envelope: EmailEnvelope): EmailSenderInfo =
        classify(envelope.fromRaw, envelope.hasListUnsubscribe, envelope.precedence)

    fun classify(fromRaw: String, hasListUnsubscribe: Boolean = false, precedence: String? = null): EmailSenderInfo {
        val bulkHeader = hasListUnsubscribe || precedence.orEmpty().trim().lowercase(Locale.ROOT) in setOf("bulk", "list", "junk")
        // Reject ambiguous lists, groups and malformed addresses; never inspect the display name for domains.
        val sender = runCatching {
            require(!fromRaw.contains('\r') && !fromRaw.contains('\n'))
            InternetAddress.parse(fromRaw, true).single().also {
                require(!it.isGroup)
                it.validate()
            }
        }.getOrNull()
        val address = sender?.address?.lowercase(Locale.ROOT).orEmpty()
        val domain = address.substringAfterLast('@', "")
        val validDomain = domain.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*(?:\\.[a-z0-9]+(?:-[a-z0-9]+)*)+"))
        if (sender == null || !validDomain) return EmailSenderInfo(
            fromRaw, "", "", "", "", EmailSenderTier.UNKNOWN, bulkHeader,
        )
        val labels = domain.split('.')
        val promo = bulkHeader || labels.dropLast(2).any { it in promoLabels } ||
            ignoredDomains.any { domain == it || domain.endsWith(".$it") }
        val tier = when {
            promo -> EmailSenderTier.UNKNOWN
            domain in banks -> EmailSenderTier.BANK_OR_CARD
            domain in investments -> EmailSenderTier.INVESTMENT
            domain in upi || address in googlePay -> EmailSenderTier.UPI_APP
            else -> EmailSenderTier.UNKNOWN
        }
        // Display grouping only, never used to grant trust (not a general public suffix implementation).
        val suffixSize = if (domain.endsWith(".bank.in") || domain.endsWith(".co.in")) 3 else 2
        return EmailSenderInfo(fromRaw, sender.personal.orEmpty(), address, domain,
            labels.takeLast(suffixSize).joinToString("."), tier, promo)
    }
}

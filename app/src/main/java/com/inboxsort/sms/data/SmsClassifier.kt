package com.inboxsort.sms.data

object SmsClassifier {

    private val businessHeaderRegex = Regex("^[A-Za-z]{2}-[A-Za-z0-9]{3,10}$")

    private val otpKeywordsRegex = Regex(
        "\b(otp|one[\s-]?time[\s-]?password|verification code|security code|login code|pin is|do not share|valid for \d+)\b",
        RegexOption.IGNORE_CASE
    )

    private val otpCodeRegex = Regex(
        "(?:otp|code|pin|password|is|:|\s)\s*(\d{4,8})\b",
        RegexOption.IGNORE_CASE
    )

    private val fallbackOtpDigitsRegex = Regex("\b(\d{4,8})\b")

    private val amountRegex = Regex(
        "(?:rs\.?|inr|₹)\s*([0-9,]+(?:\.\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val balanceRegex = Regex(
        "(?:avl\.?\s*bal(?:ance)?|avbl\.?\s*bal(?:ance)?|available\s+balance|bal(?:ance)?)\s*(?:is|:)?\s*(?:rs\.?|inr|₹)\s*([0-9,]+(?:\.\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val accountRegex = Regex(
        "(?:a/c|acct|account|card)\s*(?:no\.?|ending|xx|x+|\*+)?\s*[x*]*([0-9]{3,4})\b",
        RegexOption.IGNORE_CASE
    )

    private val debitRegex = Regex(
        "\b(debited|spent|withdrawn|paid|sent\s+(?:rs|inr|₹)|purchase|deducted|charged|upi\s+payment)\b",
        RegexOption.IGNORE_CASE
    )

    private val creditRegex = Regex(
        "\b(credited|received|deposited|refund|cashback\s+of|added\s+to|salary)\b",
        RegexOption.IGNORE_CASE
    )

    private val promoRegex = Regex(
        "\b(offer|discount|cashback|sale|deal|flat\s+\d+%|up\s*to\s+\d+%|unsubscribe|opt\s*out|pre-?approved|loan|credit\s+card\s+limit|voucher|coupon|promo|limited\s+time|hurry|shop\s+now|t&c\s+apply|congratulations|win\s+rs|reward\s+points)\b",
        RegexOption.IGNORE_CASE
    )

    fun isBusinessSender(address: String): Boolean {
        val clean = address.trim()
        if (businessHeaderRegex.matches(clean)) return true
        val digitsOnly = clean.filter { it.isDigit() }
        return digitsOnly.length < 7 && clean.any { it.isLetter() }
    }

    fun extractOtp(body: String): String? {
        if (!otpKeywordsRegex.containsMatchIn(body)) return null
        val match = otpCodeRegex.find(body)
        if (match != null) return match.groupValues[1]
        return fallbackOtpDigitsRegex.find(body)?.groupValues?.get(1)
    }

    fun extractTransaction(body: String): ParsedTransaction? {
        val hasDebit = debitRegex.containsMatchIn(body)
        val hasCredit = creditRegex.containsMatchIn(body)
        if (!hasDebit && !hasCredit) return null

        val amountMatch = amountRegex.find(body) ?: return null
        val rawAmount = amountMatch.groupValues[1].replace(",", "")
        val amount = rawAmount.toDoubleOrNull() ?: return null

        val type = when {
            hasDebit && !hasCredit -> TxnType.DEBIT
            hasCredit && !hasDebit -> TxnType.CREDIT
            else -> {
                val debitIdx = debitRegex.find(body)?.range?.first ?: Int.MAX_VALUE
                val creditIdx = creditRegex.find(body)?.range?.first ?: Int.MAX_VALUE
                if (debitIdx < creditIdx) TxnType.DEBIT else TxnType.CREDIT
            }
        }

        val acct = accountRegex.find(body)?.groupValues?.get(1)
        val balRaw = balanceRegex.find(body)?.groupValues?.get(1)?.replace(",", "")
        val balance = balRaw?.toDoubleOrNull()

        return ParsedTransaction(
            amount = amount,
            type = type,
            accountLast4 = acct,
            balance = balance
        )
    }

    fun classify(address: String, body: String): SmsCategory {
        if (extractOtp(body) != null) return SmsCategory.OTP
        if (extractTransaction(body) != null) return SmsCategory.TRANSACTIONS

        val promoMatches = promoRegex.findAll(body).count()
        if (promoMatches >= 2 || (isBusinessSender(address) && promoMatches >= 1)) {
            return SmsCategory.PROMOTIONS
        }
        return SmsCategory.PERSONAL
    }
}

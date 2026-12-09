package com.upitracker.app.parse

/**
 * Turns a bank transaction SMS into a [ParsedTransaction].
 *
 * One general engine handles every bank: Indian bank alerts all carry the same pieces
 * (amount, debit/credit word, masked account, UPI reference, payee), just in different
 * orders. The payee patterns below are ordered from the most bank-specific shapes
 * (Axis/IndusInd `UPI/P2M/...`, SBI `trf to`, ICICI `; X credited`) to the general `to X`.
 */
object BankSmsParser {

    // Never a transaction, wherever the words appear.
    private val IGNORE = listOf(
        // A one-time code, not the "Never share your OTP" footer under real alerts.
        Regex("""\b\d{4,8}\b[^.]{0,30}\botp\b|\botp\b[^.]{0,30}\b\d{4,8}\b|one[ -]time password|verification code|\bcode is\b"""),
        Regex("""has requested|is requesting|collect request|payment request|requested money"""),
        // Advance notice of a debit: the real debit SMS comes later.
        Regex("""\b(will|to) be (auto[- ]?)?debited\b|\bpre-?debit\b"""),
        Regex("""(mandate|autopay|standing instruction)\b[^.]{0,60}\b(created|registered|set up|activated|successfully set)"""),
    )
    // Statements, bills and offers, unless the SMS also says money actually moved ("…debited
    // towards EMI. Next EMI due date 05-12" is a real debit).
    private val NOTICES = Regex(
        """amount due|total due|due date|due by|is due|min(imum)? amt due|minimum amount|bill generated|statement (is ready|generated)|""" +
            """pre-?approved|apply now|get up ?to|loan offer|click here to apply""",
    )
    private val MONEY_MOVED = Regex("""\b(debited|deducted|spent|withdrawn|credited)\b""")
    // A failed payment isn't one, but "…credited towards reversal of failed UPI txn" is money back.
    private val FAILED = Regex("""\b(failed|declined|unsuccessful|could not be processed|has been rejected|is pending)\b""")
    private val REVERSAL = Regex("""\brevers(ed|al)\b|\brefund|credited back""")

    // "Debit Card" is the card's name, not a debit: "Debit Card XX1234 has been credited with a
    // refund" is money in. It only counts as a debit when nothing else says which way it went.
    private val DEBIT_WORDS = Regex("""\b(debited|debit(?!\s*card)|sent|paid|spent|withdrawn|transferred|deducted|purchase)\b""")
    private val DEBIT_CARD = Regex("""\bdebit\s*card\b""")
    // "has a credit by Transfer" (SBI) counts; "credit card" and "credit limit" don't.
    private val CREDIT_WORDS = Regex("""\b(credited|credit(?!\s*(card|limit|score))|received|deposited|refund|refunded|reversed|cashback)\b""")
    // Bank of Baroda: "Rs.70.00 Dr. from A/C XX1234 and Cr. to xyz@paytm": whichever comes first.
    private val DR = Regex("""\bdr\b""")
    private val CR = Regex("""\bcr\b""")

    private val CURRENCY_AMOUNT = Regex("""(?i)(?<![a-z])(?:rs\.?|inr|₹)\s*:?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    private val KEYWORD_AMOUNT = Regex("""(?i)\b(?:debited|credited)\s+(?:by|for|with)\s+([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    // Whole words, so a payee like "BALAJI" before the amount isn't mistaken for "Bal".
    private val BALANCE_CONTEXT = Regex("""\b(?:bal|balance|limit|lmt|avl\w*|avbl\w*|available)\b""")
    private val SPACES = Regex("""\s+""")

    private val ACCOUNT = Regex("""(?i)\b(?:a/?c|acct|account|card)(?:\s*no\.?)?(?:\s*ending(?:\s+(?:with|in))?)?[\s:.\-]*([x*.]*\s?[0-9x*]*?[0-9]{3,6})\b""")

    private val REFERENCE_PATTERNS = listOf(
        Regex("""(?i)UPI/P2[AMP]/(\d{9,16})"""),
        Regex("""(?i)\b(?:upi\s*ref(?:erence)?|ref(?:erence)?|refno|rrn|utr|txn\s*id|transaction\s*id)(?:\s*(?:no|number|num|id))?\.?(?:\s+is)?[\s:#\-]*(\d{9,16})"""),
        Regex("""(?i)\bUPI[\s:/\-]+(\d{9,16})"""),
    )
    private val TWELVE_DIGITS = Regex("""(?<!\d)(\d{12})(?!\d)""")
    private val INDIAN_MOBILE_WITH_CODE = Regex("""^91[6-9]\d{9}$""")

    // Ends a payee name: " on <date>", "(", " ref", " upi", ",", sentence end, newline.
    private const val NAME_END = """(?=\s+on\s|\s*\(|\s+ref\b|\s+upi\b|\s*,|\.\s|\.$|\n|$)"""

    private val DEBIT_NAME_PATTERNS = listOf(
        Regex("""(?i)UPI/P2[AM]/\d+/([^/\n]+?)(?:/|\n|\.?\s*(?:not you|sms|avl|avail|bal|call)\b|\.?$)"""),
        Regex("""(?i)UPI-\d{9,16}-([^.\n]+?)(?:\.|\n|$|\s+avl)"""),
        Regex("""(?i)\btrf to\s+(.+?)\s+ref"""),
        Regex("""(?i);\s*(.+?)\s+credited"""),
        Regex("""(?i)\bat\s+([A-Za-z][^\n]*?)\s+on\s+\d"""),
        Regex("""(?i)\d{1,2}[-/ ][a-z]{3}[-/ ]\d{2,4}\s+(?:on|at)\s+(.+?)(?:\.\s|\.$|\n|$)"""),
        Regex("""(?i)\bto[:\s]+(?:vpa\s+)?(.+?)$NAME_END"""),
    )

    private val CREDIT_NAME_PATTERNS = listOf(
        Regex("""(?i)UPI/P2[AM]/\d+/([^/\n]+?)(?:/|\n|\.?\s*(?:not you|sms|avl|avail|bal|call)\b|\.?$)"""),
        Regex("""(?i)\bfrom\s+(?:vpa\s+)?(.+?)$NAME_END"""),
        Regex("""(?i)\bby\s+(?:vpa\s+)?(.+?)$NAME_END"""),
    )

    private val REJECT_NAME = Regex("""^(?:upi[\s:/\-]|a/?c\b|acct|account\b|your\b|ur\b|(?:rs|inr)\.?\s*:?\s*\d|\d)|\b(?:a/?c|acct|card)\s*(?:no\.?\s*)?[x*.\d]|\bnot you\b|\bbank a/?c\b""")

    fun parse(sender: String, body: String): ParsedTransaction? {
        if (!Banks.isBusinessSender(sender)) return null
        // TRAI's "-P" suffix marks promotional senders: never a real transaction alert.
        if (sender.trim().uppercase().endsWith("-P")) return null
        val text = body.replace('\u00A0', ' ').trim()
        val lower = text.lowercase()
        if (IGNORE.any { it.containsMatchIn(lower) }) return null
        if (NOTICES.containsMatchIn(lower) && !MONEY_MOVED.containsMatchIn(lower)) return null
        if (FAILED.containsMatchIn(lower) && !REVERSAL.containsMatchIn(lower)) return null

        val type = detectType(lower) ?: return null
        val amount = extractAmount(text) ?: return null
        val senderBank = Banks.fromSender(sender)
        val bank = senderBank ?: Banks.fromBody(text)
        val account = extractAccount(text)
        val reference = extractReference(text)
        var vpa = VPA_REGEX.find(text)?.groupValues?.get(1)

        // An unknown sender must at least name an account; a known bank needs some transaction marker.
        if (bank == null && account == null) return null
        if (account == null && reference == null && vpa == null) return null

        var name: String? = null
        val patterns = if (type == TxnType.DEBIT) DEBIT_NAME_PATTERNS else CREDIT_NAME_PATTERNS
        for (pattern in patterns) {
            val candidate = pattern.find(text)?.groupValues?.get(1) ?: continue
            val (candidateVpa, candidateName) = splitVpa(candidate)
            if (candidateVpa != null) {
                // The payee's UPI ID, not the first one in the SMS (which can be your own).
                vpa = candidateVpa
                name = candidateName?.let(::cleanName)
                break
            }
            name = cleanName(candidate) ?: continue
            break
        }

        return ParsedTransaction(
            amountPaise = amount,
            type = type,
            payeeName = name,
            payeeVpa = vpa?.lowercase(),
            accountLast4 = account,
            reference = reference,
            institution = bank?.name,
            trustedSender = senderBank != null,
        )
    }

    private fun detectType(lower: String): TxnType? {
        val credit = CREDIT_WORDS.find(lower)?.range?.first
        val debit = DEBIT_WORDS.find(lower)?.range?.first
            ?: DEBIT_CARD.find(lower)?.range?.first?.takeIf { credit == null } // "Debit Card XX used for Rs.500"
        return when {
            debit == null && credit == null -> {
                val dr = DR.find(lower)?.range?.first
                val cr = CR.find(lower)?.range?.first
                when {
                    dr == null && cr == null -> null
                    cr == null || (dr != null && dr < cr) -> TxnType.DEBIT
                    else -> TxnType.CREDIT
                }
            }
            credit == null -> TxnType.DEBIT
            debit == null -> TxnType.CREDIT
            debit < credit -> TxnType.DEBIT
            else -> TxnType.CREDIT
        }
    }

    private fun extractAmount(text: String): Long? {
        for (match in CURRENCY_AMOUNT.findAll(text)) {
            val before = text.substring(maxOf(0, match.range.first - 20), match.range.first).lowercase()
            if (BALANCE_CONTEXT.containsMatchIn(before)) continue
            parseAmountToPaise(match.groupValues[1])?.let { return it }
        }
        return KEYWORD_AMOUNT.find(text)?.groupValues?.get(1)?.let(::parseAmountToPaise)
    }

    private fun extractAccount(text: String): String? =
        ACCOUNT.find(text)?.groupValues?.get(1)?.filter { it.isDigit() }?.takeLast(4)

    private fun extractReference(text: String): String? {
        for (pattern in REFERENCE_PATTERNS) {
            pattern.find(text)?.let { return it.groupValues[1] }
        }
        return TWELVE_DIGITS.findAll(text)
            .map { it.groupValues[1] }
            .firstOrNull { !INDIAN_MOBILE_WITH_CODE.matches(it) }
    }

    /** "swiggy@icici SWIGGY" -> ("swiggy@icici", "SWIGGY"); "SWIGGY" -> (null, "SWIGGY"). */
    private fun splitVpa(candidate: String): Pair<String?, String?> {
        val trimmed = candidate.trim()
        val first = trimmed.substringBefore(' ')
        val match = VPA_REGEX.matchEntire(first.trimEnd('.', ',', ')')) ?: return null to trimmed
        val rest = trimmed.substringAfter(' ', "").trim()
        return match.groupValues[1] to rest.ifEmpty { null }
    }

    private fun cleanName(raw: String): String? {
        val s = raw.trim().trim('.', ',', ';', ':', '-', '(', ')', '/', '*').trim()
            .replace(SPACES, " ")
        if (s.length < 2 || s.length > 60) return null
        if (s.none { it.isLetter() }) return null
        if (REJECT_NAME.containsMatchIn(s.lowercase())) return null
        return s
    }
}

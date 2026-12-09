package com.upitracker.app.parse

/** Reads "Paid ₹250 to Swiggy"-style notifications from UPI apps. Backup for missing bank SMS. */
object NotificationParser {

    val PAYMENT_APPS = mapOf(
        "net.one97.paytm" to "Paytm",
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.phonepe.app" to "PhonePe",
        "in.org.npci.upiapp" to "BHIM",
        "in.amazon.mShop.android.shopping" to "Amazon Pay",
        "com.dreamplug.androidapp" to "CRED",
        "com.mobikwik_new" to "MobiKwik",
        "money.super.payments" to "super.money",
        "com.naviapp" to "Navi",
    )

    private val IGNORE = Regex(
        // Marketing from these apps ("Deal: get ₹500 off when you pay…") must never become a payment.
        """(?i)\b(request(?:ed|ing)?|remind(?:er)?|offer|won|win|scratch|reward|due|failed|declined|pending|expir\w*|collect|bill is|cashback of|claim|deal|sale|discount|coupon|voucher)\b|%\s*off""",
    )

    private const val AMOUNT = """(?:rs\.?|₹|inr)\s*(?<amt>[0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private const val NAME = """(?<name>.+?)(?:\s+(?:via|using|from|on|is|was|successful(?:ly)?)\b|[.!\n]|$)"""

    private val DEBIT_PATTERNS = listOf(
        Regex("""(?i)(?:paid|sent|payment of)\s*$AMOUNT\s+(?:successfully\s+)?to\s+$NAME"""),
        Regex("""(?i)$AMOUNT\s+(?:paid|sent)\s+(?:successfully\s+)?to\s+$NAME"""),
        Regex("""(?i)(?:paid|payment)\s+to\s+(?<name>.+?)\s+(?:of|for)\s+$AMOUNT"""),
    )

    private val CREDIT_PATTERNS = listOf(
        Regex("""(?i)(?:received|got)\s*$AMOUNT\s+from\s+$NAME"""),
        Regex("""(?i)(?<name>[A-Za-z][\w .]+?)\s+(?:sent|paid)\s+you\s+$AMOUNT"""),
    )

    fun appName(packageName: String): String? = PAYMENT_APPS[packageName]

    fun parse(packageName: String, title: String, text: String): ParsedTransaction? {
        val app = appName(packageName) ?: return null
        val combined = listOf(title, text).filter { it.isNotBlank() }.joinToString(". ")
        if (IGNORE.containsMatchIn(combined)) return null

        for ((type, patterns) in listOf(TxnType.CREDIT to CREDIT_PATTERNS, TxnType.DEBIT to DEBIT_PATTERNS)) {
            for (pattern in patterns) {
                val match = pattern.find(combined) ?: continue
                val amount = match.groups["amt"]?.value?.let(::parseAmountToPaise) ?: continue
                // "Money received. Rahul Kumar paid you ₹500": the name is only the last sentence's.
                val rawName = match.groups["name"]?.value?.substringAfterLast(". ")?.trim()?.trimEnd('.', ',', '!')
                val vpa = rawName?.let { VPA_REGEX.matchEntire(it)?.groupValues?.get(1) }
                    ?: VPA_REGEX.find(combined)?.groupValues?.get(1)
                val name = rawName?.takeIf { it.isNotBlank() && VPA_REGEX.matchEntire(it) == null }
                return ParsedTransaction(
                    amountPaise = amount,
                    type = type,
                    payeeName = name,
                    payeeVpa = vpa?.lowercase(),
                    accountLast4 = null,
                    reference = null,
                    institution = app,
                )
            }
        }
        return null
    }
}

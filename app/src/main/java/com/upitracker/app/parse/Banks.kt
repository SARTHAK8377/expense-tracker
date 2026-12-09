package com.upitracker.app.parse

data class Bank(
    val name: String,
    /** Codes inside SMS sender IDs, e.g. "HDFCBK" in "VM-HDFCBK-S". */
    val senderCodes: List<String>,
    /** Lowercase phrases that identify the bank inside the SMS body. */
    val bodyNames: List<String>,
)

object Banks {
    val all = listOf(
        Bank("SBI", listOf("SBIUPI", "SBIINB", "SBIPSG", "CBSSBI", "ATMSBI", "SBICRD", "SBYONO"), listOf("-sbi", "state bank of india", "sbi upi")),
        Bank("HDFC", listOf("HDFCBK", "HDFCBN", "HDFCCC"), listOf("hdfc bank")),
        Bank("ICICI", listOf("ICICIB", "ICICIT", "ICICIO"), listOf("icici bank")),
        Bank("Axis", listOf("AXISBK", "AXISMR"), listOf("axis bank")),
        Bank("Kotak", listOf("KOTAKB", "KOTAK"), listOf("kotak bank", "kotak mahindra")),
        Bank("PNB", listOf("PNBSMS", "PNBBNK"), listOf("pnb one", "-pnb", "punjab national")),
        Bank("Bank of Baroda", listOf("BOBTXN", "BOBSMS", "BOBCRD"), listOf("bank of baroda")),
        Bank("Canara", listOf("CANBNK", "CNRBNK"), listOf("canara bank")),
        Bank("Union Bank", listOf("UBOIND", "UNIONB", "UBINMB"), listOf("union bank")),
        Bank("IndusInd", listOf("INDUSB", "INDUSL"), listOf("indusind bank")),
        Bank("IDFC First", listOf("IDFCFB", "IDFCBK"), listOf("idfc first")),
        Bank("Yes Bank", listOf("YESBNK", "YESBK"), listOf("yes bank")),
    )

    /** "VM-HDFCBK-S" -> "HDFCBK". */
    fun normalizeSender(sender: String): String =
        sender.trim().uppercase()
            .replace(OPERATOR_PREFIX, "")
            .replace(TYPE_SUFFIX, "")

    private val OPERATOR_PREFIX = Regex("^[A-Z]{2}-")
    private val TYPE_SUFFIX = Regex("-[A-Z]$")

    /** Banks send from alphanumeric headers; a plain phone number is a person (or a scammer). */
    fun isBusinessSender(sender: String): Boolean = sender.any { it.isLetter() }

    fun fromSender(sender: String): Bank? {
        val code = normalizeSender(sender)
        return all.firstOrNull { bank -> bank.senderCodes.any { code.contains(it) } }
    }

    fun fromBody(body: String): Bank? {
        val lower = body.lowercase()
        return all.firstOrNull { bank -> bank.bodyNames.any { lower.contains(it) } }
    }
}

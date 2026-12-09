package com.upitracker.app.parse

import java.security.MessageDigest

/** "1,23,456.5" -> 12345650 paise. Returns null for zero or unparseable values. */
fun parseAmountToPaise(raw: String): Long? {
    val cleaned = raw.replace(",", "").trim().trimEnd('.')
    val value = cleaned.toBigDecimalOrNull() ?: return null
    val paise = value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
    return paise.takeIf { it > 0 }
}

/** Lowercase, everything except letters and digits becomes a single space. */
fun normalizeWords(text: String): String =
    text.lowercase().replace(NON_WORD, " ").trim()

private val NON_WORD = Regex("[^a-z0-9]+")

/** UPI ID such as `swiggy@icici`. Rejects e-mail addresses like `care@bank.com`. */
internal val VPA_REGEX = Regex("""(?i)(?<![\w.\-])([a-z0-9][a-z0-9.\-_]{1,63}@[a-z][a-z0-9]{1,30})(?![\w@]|\.\w)""")

fun sha1(text: String): String =
    MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }

package com.upitracker.app.categorize

import com.upitracker.app.parse.normalizeWords

/**
 * Whole-word keyword lookup. Longer keywords win ("swiggy instamart" beats "swiggy").
 * With [glued], keywords of 5+ letters also match text run together, as long as the keyword
 * starts a word: "zeptonow" still hits "zepto", but "prakasam" doesn't hit "akasa".
 * Leave [glued] off for generic shop words, where it turns people into shops
 * ("KIRAN ARORA" would contain "kirana", "SWEETY" would contain "sweet").
 */
class KeywordMatcher(entries: Map<String, List<String>>, private val glued: Boolean = true) {

    private class Keyword(val words: String, val compact: String, val category: String)

    private val keywords: List<Keyword> = entries
        .flatMap { (category, words) -> words.map { normalizeWords(it) to category } }
        .sortedByDescending { it.first.length }
        .map { (w, category) -> Keyword(w, w.replace(" ", ""), category) }

    /**
     * @param truncatedTail last word of a name the bank cut short ("SWEE" of "M S BALAJI SWEE");
     * it also matches any single-word keyword it is the start of ("sweets").
     */
    fun match(vararg texts: String?, truncatedTail: String? = null): String? {
        val normalized = texts.filterNotNull().joinToString(" ") { normalizeWords(it) }.trim()
        if (normalized.isEmpty()) return null
        val padded = " $normalized "
        val compact = normalized.replace(" ", "")
        // Where each word begins once the spaces are gone, and how long that word is.
        val words = if (!glued) emptyList() else buildList {
            var at = 0
            normalized.split(' ').filter { it.isNotEmpty() }.forEach { add(at to it.length); at += it.length }
        }
        for (k in keywords) {
            if (padded.contains(" ${k.words} ")) return k.category
            // Glued into a longer word, the rest must be 2+ letters: "zeptonow" is Zepto, but
            // "shelly" is a name, not Shell.
            if (glued && k.compact.length >= 5 && words.any { (at, len) ->
                    compact.startsWith(k.compact, at) && (k.compact.length > len || len - k.compact.length >= 2)
                }
            ) return k.category
        }
        // 4+ letters: a 3-letter tail like "RAI" or "SHA" is far more often a surname than a cut-off shop word.
        val tail = truncatedTail?.let(::normalizeWords)?.takeIf { it.length >= 4 && ' ' !in it } ?: return null
        return keywords.firstOrNull { k -> ' ' !in k.words && k.words.length > tail.length && k.words.startsWith(tail) }?.category
    }

    companion object {
        /**
         * ICICI and some other banks cut the payee name to 15 characters, so the last word of a
         * 14–16 character name is probably incomplete. Returns that word, or null.
         */
        fun truncatedTail(name: String?): String? {
            val trimmed = name?.trim() ?: return null
            if (trimmed.length !in 14..16) return null
            return trimmed.substringAfterLast(' ', "").takeIf { it.isNotEmpty() && it != trimmed }
        }
    }
}

package dev.omalauncher.widgets.lang

import java.text.Normalizer

// Tiers are 100 apart so a usage boost (under 100) reorders within a tier, never across.

private const val EXACT = 600
private const val PREFIX = 500
private const val WORD_PREFIX = 400
private const val INITIALS = 300
private const val SUBSTRING = 200
private const val SUBSEQUENCE = 100

/** Combining marks left behind by NFD, so "Café" and "cafe" compare equal. */
private fun stripMarks(s: String): String {
    var hasMark = false
    for (i in s.indices) {
        if (Character.getType(s[i]) == Character.NON_SPACING_MARK.toInt() ||
            Character.getType(s[i]) == Character.COMBINING_SPACING_MARK.toInt() ||
            Character.getType(s[i]) == Character.ENCLOSING_MARK.toInt()
        ) {
            hasMark = true
            break
        }
    }
    if (!hasMark) return s
    val out = StringBuilder(s.length)
    for (i in s.indices) {
        val t = Character.getType(s[i])
        if (t != Character.NON_SPACING_MARK.toInt() && t != Character.COMBINING_SPACING_MARK.toInt() && t != Character.ENCLOSING_MARK.toInt()) {
            out.append(s[i])
        }
    }
    return out.toString()
}

/** Unicode: İ lowercases to i plus a combining dot, so lowercasing comes before stripping marks. */
fun foldAccents(s: String): String {
    if (s.all { it < '\u0080' }) return s.lowercase()
    val lower = s.lowercase()
    val nfd = if (Normalizer.isNormalized(lower, Normalizer.Form.NFD)) lower else Normalizer.normalize(lower, Normalizer.Form.NFD)
    return stripMarks(nfd)
}

private fun split(folded: String): List<String> {
    val words = ArrayList<String>(4)
    var start = -1
    var i = 0
    while (i < folded.length) {
        val c = folded.codePointAt(i)
        if (isWordChar(c)) {
            if (start < 0) start = i
        } else if (start >= 0) {
            words += folded.substring(start, i)
            start = -1
        }
        i += Character.charCount(c)
    }
    if (start >= 0) words += folded.substring(start)
    return words
}

private fun isWordChar(c: Int) =
    Character.isLetter(c) ||
        when (Character.getType(c).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }

private fun words(s: String) = split(foldAccents(s))

private class Query(
    raw: String,
) {
    val text = foldAccents(raw.trim())
    val words = split(text)
}

fun matchScore(
    name: String,
    query: String,
): Int = score(foldAccents(name), Query(query))

fun aliasScore(
    alias: String?,
    query: String,
): Int = if (alias == null) 0 else aliasScore(alias, Query(query))

private fun aliasScore(
    alias: String,
    query: Query,
): Int = if ('\n' !in alias) score(foldAccents(alias), query) else alias.split('\n').maxOf { score(foldAccents(it), query) }

private fun score(
    n: String,
    query: Query,
): Int {
    val q = query.text
    if (q.isEmpty()) return 0
    if (n == q) return EXACT
    if (n.startsWith(q)) return PREFIX
    val queryWords = query.words
    if (queryWords.size == 1 && q == queryWords[0]) {
        if (!isSubsequence(q, n)) return 0
    } else if (queryWords.size > 1 && !queryWords.all { it in n }) {
        return if (q in n) SUBSTRING else 0
    }
    val nameWords = split(n)
    return when {
        queryWords.isNotEmpty() && queryWords.all { w -> nameWords.any { it.startsWith(w) } } -> WORD_PREFIX
        queryWords.size == 1 && q.length >= 2 && nameWords.size > 1 && initialsStart(nameWords, q) -> INITIALS
        q in n -> SUBSTRING
        queryWords.size == 1 && isSubsequence(q, n) -> SUBSEQUENCE
        else -> 0
    }
}

private fun initialsStart(
    nameWords: List<String>,
    q: String,
): Boolean {
    if (q.length > nameWords.size) return false
    for (i in q.indices) if (nameWords[i][0] != q[i]) return false
    return true
}

private fun isSubsequence(
    needle: String,
    hay: String,
): Boolean {
    var i = 0
    for (c in hay) if (i < needle.length && c == needle[i]) i++
    return i == needle.length
}

fun isStrongMatch(
    score: Int,
    query: String,
) = score >= INITIALS && '\n' !in query && words(query).size <= 2

fun <T> rankMatches(
    items: List<T>,
    query: String,
    name: (T) -> String,
    boost: (T) -> Int = { 0 },
    alias: (T) -> String? = { null },
): List<Pair<T, Int>> {
    val q = Query(query)
    if (q.text.isEmpty()) return emptyList()
    val hits = ArrayList<Ranked<T>>()
    for (item in items) {
        val n = name(item)
        val folded = foldAccents(n)
        val s = maxOf(score(folded, q), alias(item)?.let { aliasScore(it, q) } ?: 0)
        if (s > 0) hits += Ranked(item, s, s + boost(item).coerceIn(0, 99), n.length, folded)
    }
    hits.sortWith(compareByDescending<Ranked<T>> { it.order }.thenBy { it.length }.thenBy { it.folded })
    return hits.map { it.item to it.score }
}

private class Ranked<T>(
    val item: T,
    val score: Int,
    val order: Int,
    val length: Int,
    val folded: String,
)

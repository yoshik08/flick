package dev.flick

import java.text.Normalizer

/**
 * Precomputed at index time (never per keystroke): the normalized label (lowercase, diacritics removed),
 * where each word starts in it (spaces/punctuation and camelCase boundaries), and the initials.
 */
internal class MatchKey(val norm: String, val wordStarts: IntArray, val initials: String) {
    companion object {
        fun of(label: String): MatchKey {
            val norm = StringBuilder(label.length)
            val starts = ArrayList<Int>(4)
            val initials = StringBuilder(4)
            var prev = ' '
            for (c in label) {
                val letterOrDigit = Character.isLetterOrDigit(c)
                val wordStart = letterOrDigit && (!Character.isLetterOrDigit(prev) || (Character.isLowerCase(prev) && Character.isUpperCase(c)))
                val at = norm.length
                Text.appendNormalized(norm, c)
                if (wordStart && norm.length > at) {
                    starts += at
                    initials.append(norm[at])
                }
                prev = c
            }
            return MatchKey(norm.toString(), starts.toIntArray(), initials.toString())
        }
    }
}

internal object Text {
    /** Lowercase + strip diacritics. ASCII fast path: no allocation beyond the result. */
    fun normalize(s: CharSequence): String {
        val sb = StringBuilder(s.length)
        for (c in s) appendNormalized(sb, c)
        return sb.toString()
    }

    fun appendNormalized(sb: StringBuilder, c: Char) {
        if (c.code < 128) {
            sb.append(if (c in 'A'..'Z') c + 32 else c)
            return
        }
        for (d in Normalizer.normalize(c.toString(), Normalizer.Form.NFD)) {
            if (Character.getType(d) != Character.NON_SPACING_MARK.toInt()) sb.append(d.lowercaseChar())
        }
    }
}

/**
 * Ranking (SPEC §Plugins): prefix > word-start > initials ("gm" → Google Maps) > subsequence,
 * then frecency, then alphabetical. Pure functions, unit-tested with a 40-name fixture.
 */
internal object Matcher {
    const val NONE = 0
    const val SUBSEQUENCE = 1
    const val INITIALS = 2
    const val WORD_START = 3
    const val PREFIX = 4

    /** [q] must already be normalized and non-empty. */
    fun tier(q: String, k: MatchKey): Int {
        val n = k.norm
        if (n.startsWith(q)) return PREFIX
        for (i in k.wordStarts) if (i > 0 && n.startsWith(q, i)) return WORD_START
        if (q.length >= 2 && k.initials.startsWith(q)) return INITIALS
        return if (isSubsequence(q, n)) SUBSEQUENCE else NONE
    }

    fun isSubsequence(q: String, s: String): Boolean {
        var j = 0
        for (i in s.indices) {
            if (s[i] == q[j] && ++j == q.length) return true
        }
        return false
    }

    /**
     * Top [limit] entries for [query] (raw user text). [frecency] gives each entry's current score.
     * Allocation is limited to the matches; 300 entries take well under a millisecond.
     */
    fun <T> rank(query: CharSequence, entries: List<T>, key: (T) -> MatchKey, frecency: (T) -> Double, limit: Int): List<T> {
        val q = Text.normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        // "whats app", "you tube": the label may join what the user split. Only a prefix or word-start counts,
        // so a typed question doesn't turn into an app.
        val joined = if (' ' in q) q.replace(" ", "") else null
        val hits = ArrayList<Hit<T>>()
        for (e in entries) {
            val k = key(e)
            var t = tier(q, k)
            if (t == NONE && joined != null) t = tier(joined, k).let { if (it >= WORD_START) it else NONE }
            if (t != NONE) hits += Hit(e, t, frecency(e), k.norm)
        }
        hits.sortWith(HIT_ORDER)
        val out = ArrayList<T>(minOf(limit, hits.size))
        for (i in 0 until minOf(limit, hits.size)) {
            @Suppress("UNCHECKED_CAST")
            out += hits[i].entry as T
        }
        return out
    }

    private class Hit<T>(val entry: T, val tier: Int, val frecency: Double, val norm: String)

    private val HIT_ORDER = Comparator<Hit<*>> { a, b ->
        when {
            a.tier != b.tier -> b.tier - a.tier
            a.frecency != b.frecency -> b.frecency.compareTo(a.frecency)
            else -> a.norm.compareTo(b.norm)
        }
    }
}

package org.futo.inputmethod.latin.voicetrain

/** Characters [start, end) of the committed text that another beam heard as [suggestions]. */
data class UnsureSpan(val start: Int, val end: Int, val suggestions: List<String>)

/**
 * Finds where the runner-up beams disagree with the committed text. Words are compared without
 * case or punctuation, so only differences in the words themselves are flagged.
 */
object UnsureWords {
    private const val MAX_WORDS_IN_SPAN = 4
    private const val MAX_SUGGESTIONS = 3

    private class Word(val start: Int, val end: Int, val key: String)

    fun find(committed: String, alternatives: List<String>): List<UnsureSpan> {
        val spans = mutableListOf<MutableSpan>()
        val words = words(committed)

        for (alternative in alternatives) {
            val altWords = words(alternative)
            for (gap in gaps(words, altWords)) {
                val span = toSpan(committed, words, alternative, altWords, gap) ?: continue
                val existing = spans.firstOrNull { it.start < span.second.end && span.second.start < it.end }
                when {
                    existing == null -> spans += span.second.also { it.suggestions += span.first }
                    existing.start == span.second.start && existing.end == span.second.end -> existing.suggestions += span.first
                }
            }
        }

        return spans.sortedBy { it.start }.map { span ->
            UnsureSpan(span.start, span.end, span.suggestions.take(MAX_SUGGESTIONS))
        }
    }

    private class MutableSpan(val start: Int, val end: Int) {
        val suggestions = LinkedHashSet<String>()
    }

    /** A stretch where the two word lists differ: words [b0, b1) of the committed text against [a0, a1). */
    private data class Gap(val b0: Int, val b1: Int, val a0: Int, val a1: Int)

    private fun gaps(best: List<Word>, alt: List<Word>): List<Gap> {
        val n = best.size
        val m = alt.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            lcs[i][j] = if (best[i].key == alt[j].key) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }

        val gaps = mutableListOf<Gap>()
        var i = 0
        var j = 0
        var gapI = 0
        var gapJ = 0
        while (i < n || j < m) {
            if (i < n && j < m && best[i].key == alt[j].key) {
                if (gapI != i || gapJ != j) gaps += Gap(gapI, i, gapJ, j)
                i++; j++
                gapI = i; gapJ = j
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                j++
            } else {
                i++
            }
        }
        if (gapI != n || gapJ != m) gaps += Gap(gapI, n, gapJ, m)
        return gaps
    }

    private fun toSpan(
        committed: String, best: List<Word>,
        alternative: String, alt: List<Word>,
        gap: Gap
    ): Pair<String, MutableSpan>? {
        if (gap.a0 == gap.a1) return null // The other beam only left words out.

        // The other beam heard extra words: attach them to the word before, or else the word after.
        val widened = when {
            gap.b0 < gap.b1 -> gap
            gap.b0 > 0 -> Gap(gap.b0 - 1, gap.b1, gap.a0 - 1, gap.a1)
            gap.b1 < best.size -> Gap(gap.b0, gap.b1 + 1, gap.a0, gap.a1 + 1)
            else -> return null
        }
        if (widened.b1 - widened.b0 > MAX_WORDS_IN_SPAN || widened.a1 - widened.a0 > MAX_WORDS_IN_SPAN) return null

        val (start, end) = trimPunctuation(committed, best[widened.b0].start, best[widened.b1 - 1].end)
        val (altStart, altEnd) = trimPunctuation(alternative, alt[widened.a0].start, alt[widened.a1 - 1].end)
        if (start >= end || altStart >= altEnd) return null

        var suggestion = alternative.substring(altStart, altEnd)
        if (committed[start].isUpperCase()) suggestion = suggestion.replaceFirstChar { it.uppercaseChar() }
        if (suggestion == committed.substring(start, end)) return null
        return suggestion to MutableSpan(start, end)
    }

    private fun trimPunctuation(text: String, start: Int, end: Int): Pair<Int, Int> {
        var s = start
        var e = end
        while (s < e && !text[s].isLetterOrDigit()) s++
        while (e > s && !text[e - 1].isLetterOrDigit()) e--
        return s to e
    }

    private fun words(text: String): List<Word> =
        Regex("\\S+").findAll(text).mapNotNull { match ->
            val key = match.value.lowercase().filter { it.isLetterOrDigit() || it == '\'' }
            if (key.isEmpty()) null else Word(match.range.first, match.range.last + 1, key)
        }.toList()
}

package org.futo.inputmethod.latin.voicetrain

import org.futo.voiceinput.shared.types.TranscriptToken

/** Characters [start, end) of the committed text to underline, and what to offer instead. */
data class UnsureSpan(val start: Int, val end: Int, val suggestions: List<String>)

/**
 * Finds the words in a dictation the model was unsure of, two ways:
 * where a runner-up beam heard a different word, and where the model gave a word a low
 * probability even though every beam agreed on it. Words are compared without case or
 * punctuation, so only differences in the words themselves count.
 */
object UnsureWords {
    /** A guess, not yet measured: pick it from collected dictations (AGENTS.md, step 2). */
    const val LOW_PROBABILITY = 0.5f

    private const val MAX_WORDS_IN_SPAN = 4
    private const val MAX_SUGGESTIONS = 3
    private const val MIN_TOKEN_ALTERNATIVE_P = 0.02f

    fun find(committed: String, alternatives: List<String>, tokens: List<TranscriptToken> = emptyList()): List<UnsureSpan> {
        val spans = mutableListOf<MutableSpan>()
        val words = words(committed)

        fun add(start: Int, end: Int, suggestions: List<String>) {
            val existing = spans.firstOrNull { it.start < end && start < it.end }
            when {
                existing == null -> spans += MutableSpan(start, end).also { it.suggestions += suggestions }
                existing.start == start && existing.end == end -> existing.suggestions += suggestions
            }
        }

        for (alternative in alternatives) {
            val altWords = words(alternative)
            for (gap in gaps(words, altWords)) {
                val (span, suggestion) = beamSpan(committed, words, alternative, altWords, gap) ?: continue
                add(span.first, span.second, listOf(suggestion))
            }
        }

        val heard = tokenWords(tokens)
        for ((committedIndex, heardIndex) in matches(words, heard.map { it.word })) {
            val word = heard[heardIndex]
            if (word.minP >= LOW_PROBABILITY) continue
            val (start, end) = trimPunctuation(committed, words[committedIndex].start, words[committedIndex].end)
            if (start >= end) continue
            val original = committed.substring(start, end)
            add(start, end, word.alternatives.map { matchCase(original, it) }.filter { it != original })
        }

        return spans.sortedBy { it.start }.map { span ->
            UnsureSpan(span.start, span.end, span.suggestions.take(MAX_SUGGESTIONS))
        }
    }

    private class Word(val start: Int, val end: Int, val key: String)

    private class MutableSpan(val start: Int, val end: Int) {
        val suggestions = LinkedHashSet<String>()
    }

    /** A word as the model produced it, its least likely token, and single-token words it nearly said instead. */
    private class HeardWord(val word: Word, val minP: Float, val alternatives: List<String>)

    private fun tokenWords(tokens: List<TranscriptToken>): List<HeardWord> {
        val groups = mutableListOf<MutableList<TranscriptToken>>()
        for (token in tokens) {
            val startsWord = token.text.startsWith(" ") || groups.isEmpty()
            val onlyPunctuation = token.text.none { it.isLetterOrDigit() }
            if (startsWord && !onlyPunctuation) groups += mutableListOf(token) else groups.last() += token
        }

        return groups.mapNotNull { group ->
            val text = group.joinToString("") { it.text }
            val word = words(text).firstOrNull() ?: return@mapNotNull null
            val letterTokens = group.filter { token -> token.text.any { it.isLetterOrDigit() } }
            val alternatives = if (letterTokens.size == 1) {
                val leadingSpace = letterTokens[0].text.startsWith(" ")
                letterTokens[0].alternatives
                    .filter { it.p >= MIN_TOKEN_ALTERNATIVE_P && it.text.startsWith(" ") == leadingSpace }
                    .map { it.text.trim() }
                    .filter { alt -> alt.isNotEmpty() && alt.all { it.isLetter() || it == '\'' } }
                    .filter { key(it) != word.key }
            } else {
                emptyList()
            }
            // An unsure comma after a word says nothing about the word.
            HeardWord(word, letterTokens.minOfOrNull { it.p } ?: 1f, alternatives)
        }
    }

    /** A stretch where the two word lists differ: words [b0, b1) of the committed text against [a0, a1). */
    private data class Gap(val b0: Int, val b1: Int, val a0: Int, val a1: Int)

    /** Index pairs of a longest common subsequence of the two word lists. */
    private fun matches(best: List<Word>, alt: List<Word>): List<Pair<Int, Int>> {
        val n = best.size
        val m = alt.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            lcs[i][j] = if (best[i].key == alt[j].key) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }

        val pairs = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                best[i].key == alt[j].key -> { pairs += i to j; i++; j++ }
                lcs[i][j + 1] >= lcs[i + 1][j] -> j++
                else -> i++
            }
        }
        return pairs
    }

    private fun gaps(best: List<Word>, alt: List<Word>): List<Gap> {
        val gaps = mutableListOf<Gap>()
        var i = 0
        var j = 0
        for ((mi, mj) in matches(best, alt) + (best.size to alt.size)) {
            if (i != mi || j != mj) gaps += Gap(i, mi, j, mj)
            i = mi + 1
            j = mj + 1
        }
        return gaps
    }

    private fun beamSpan(
        committed: String, best: List<Word>,
        alternative: String, alt: List<Word>,
        gap: Gap
    ): Pair<Pair<Int, Int>, String>? {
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

        val original = committed.substring(start, end)
        val suggestion = matchCase(original, alternative.substring(altStart, altEnd))
        if (suggestion == original) return null
        return (start to end) to suggestion
    }

    private fun matchCase(original: String, suggestion: String): String =
        if (original.first().isUpperCase()) suggestion.replaceFirstChar { it.uppercaseChar() } else suggestion

    private fun trimPunctuation(text: String, start: Int, end: Int): Pair<Int, Int> {
        var s = start
        var e = end
        while (s < e && !text[s].isLetterOrDigit()) s++
        while (e > s && !text[e - 1].isLetterOrDigit()) e--
        return s to e
    }

    private fun key(word: String) = word.lowercase().filter { it.isLetterOrDigit() || it == '\'' }

    private fun words(text: String): List<Word> =
        Regex("\\S+").findAll(text).mapNotNull { match ->
            val key = key(match.value)
            if (key.isEmpty()) null else Word(match.range.first, match.range.last + 1, key)
        }.toList()
}

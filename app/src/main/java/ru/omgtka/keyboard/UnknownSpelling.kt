package ru.omgtka.keyboard

/**
 * Last resort for underlining an unknown word that has no correction candidates.
 * The caller checks full dictionary entries (including surnames), personal words
 * and unfinished completions first. This detector never generates replacements.
 */
internal class UnknownSpelling(dictionaries: Map<String, List<Lexicon.Word>>) {
    private val russian = LetterGroups('а', dictionaries["ru"].orEmpty())
    private val english = LetterGroups('a', dictionaries["en"].orEmpty())

    fun matches(
        raw: String, lang: String, before: String, manual: Set<String>,
        advice: TypingAdvice, after: String = ""
    ): Boolean {
        if (raw.length !in 10..32 || advice.automatic != null || advice.changedLayout ||
            advice.alternatives.isNotEmpty()) return false
        val groups = when (lang) {
            "ru" -> russian
            "en" -> english
            else -> return false
        }
        if (!SpellingPolicy.endsToken(after) || !SpellingPolicy.permits(raw, before)) return false
        val word = ContextLanguageModel.normalize(raw)
        if (word in manual || raw in manual) return false
        return groups.implausible(word, advice.recognized)
    }

    /**
     * Five bits per letter (ё and е share one slot), one bit for each observed
     * three-letter sequence. Both profiles total 8 KiB and contain no user data.
     */
    private class LetterGroups(private val first: Char, words: List<Lexicon.Word>) {
        private val bits = LongArray(512)
        private val ready: Boolean

        init {
            for (entry in words) {
                var code = 0
                var run = 0
                for (ch in entry.text) {
                    val letter = index(ch)
                    if (letter < 0) {
                        run = 0
                        continue
                    }
                    code = ((code shl 5) or letter) and 0x7fff
                    if (++run >= 3) {
                        val slot = code ushr 6
                        bits[slot] = bits[slot] or (1L shl (code and 63))
                    }
                }
            }
            // An empty or partial dictionary must not flag ordinary words.
            ready = bits.sumOf { it.countOneBits() } >= 1024
        }

        private fun index(ch: Char): Int = when {
            first == 'а' && ch == 'ё' -> 'е' - 'а'
            first == 'а' && ch in 'а'..'я' -> ch - 'а'
            first == 'a' && ch in 'a'..'z' -> ch - 'a'
            else -> -1
        }

        fun implausible(word: String, recognized: Boolean): Boolean {
            if (!ready) return false
            var code = 0
            var length = 0
            var letters = 0
            var missing = 0
            var independent = 0
            var lastEnd = 0
            var stretched = false
            for (i in word.indices) {
                val ch = word[i]
                val letter = index(ch)
                if (letter < 0) return false
                // Collapse expressive runs of three or more to one letter.
                // Natural doubles remain intact.
                if (i > 0 && ch == word[i - 1] &&
                    (i >= 2 && ch == word[i - 2] || i < word.lastIndex && ch == word[i + 1])) {
                    stretched = true
                    continue
                }
                letters = letters or (1 shl letter)
                code = ((code shl 5) or letter) and 0x7fff
                if (++length < 3 || (bits[code ushr 6] and (1L shl (code and 63))) != 0L) continue
                missing++
                if (length - lastEnd >= 3) {
                    independent++
                    lastEnd = length
                }
            }
            // TypingAssistant also treats every stretched word as recognized.
            // Actual dictionary hits were already excluded by the caller.
            if (recognized && !stretched) return false
            // A single typo can spoil three overlapping groups. Require damage
            // in at least three disjoint groups and across much of the word.
            return length >= 10 && letters.countOneBits() >= 5 && independent >= 3 &&
                missing >= 6 && missing * 10 >= (length - 2) * 3
        }
    }
}

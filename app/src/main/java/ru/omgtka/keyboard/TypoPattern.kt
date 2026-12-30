package ru.omgtka.keyboard

import kotlin.math.abs

/** Evidence for two edits in an already matched dictionary word. A pair of
 * arbitrary substitutions is not as informative as two adjacent-key slips.
 * The search has computed the edit distance, so only check the possible
 * alignments at the first mismatch. No extra dictionary walk or DP matrix.
 */
internal enum class TypoPattern(val bonus: Double) {
    NONE(0.0), OMISSIONS(0.70), MIXED(1.10), NEIGHBORS(1.65), SWAPS(2.60), REPEATS(2.30);

    companion object {
        private val russian = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        private val english = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

        fun neighbor(a: Char, b: Char, lang: String): Boolean {
            val rows = if (lang == "ru") russian else english
            val y = rows.indexOfFirst { a in it }
            val z = rows.indexOfFirst { b in it }
            if (y < 0 || z < 0 || abs(y-z) > 1) return false
            val x1 = rows[y].indexOf(a) + (rows[0].length-rows[y].length)*.5
            val x2 = rows[z].indexOf(b) + (rows[0].length-rows[z].length)*.5
            return abs(x1-x2) <= 1.0
        }

        private fun swap(s: String, i: Int, word: String, j: Int): Boolean =
            i < s.lastIndex && j < word.lastIndex && s[i] == word[j+1] && s[i+1] == word[j]

        private fun repeated(s: String, i: Int) = i in 1 until s.length && s[i] == s[i-1]

        // A digraph can also be typed twice by a fast alternating pair of fingers.
        private fun echoed(s: String, i: Int) =
            i >= 2 && i < s.lastIndex && s[i] == s[i-2] && s[i+1] == s[i-1]

        private fun second(s: String, word: String, start: Int, offset: Int, lang: String): TypoPattern {
            var i = start
            while (i < s.length && i+offset < word.length && s[i] == word[i+offset]) i++
            val j = i+offset
            return when (word.length-s.length-offset) {
                1 -> when {
                    !s.regionMatches(i, word, j+1, s.length-i) -> NONE
                    repeated(word, j) -> REPEATS
                    else -> OMISSIONS
                }
                -1 -> if (repeated(s, i) && s.regionMatches(i+1, word, j, s.lastIndex-i)) REPEATS else NONE
                0 -> when {
                    i == s.length -> NONE
                    swap(s, i, word, j) && s.regionMatches(i+2, word, j+2, s.length-i-2) -> SWAPS
                    neighbor(s[i], word[j], lang) && s.regionMatches(i+1, word, j+1, s.lastIndex-i) -> NEIGHBORS
                    else -> NONE
                }
                else -> NONE
            }
        }

        fun detect(s: String, word: String, lang: String): TypoPattern {
            var i = 0
            while (i < s.length && i < word.length && s[i] == word[i]) i++
            val delta = word.length - s.length
            if (delta == 2) {
                val other = second(s, word, i, 1, lang)
                return if (other == REPEATS && !repeated(word, i)) OMISSIONS else other
            }
            if (delta == -2) {
                if (echoed(s, i) && s.regionMatches(i+2, word, i, s.length-i-2)) return REPEATS
                return if (repeated(s, i)) second(s, word, i+1, -1, lang) else NONE
            }
            if (delta !in -1..1 || i == s.length || i == word.length) return NONE
            if (delta == 1 && second(s, word, i, 1, lang) != NONE) return MIXED
            if (delta == -1 && repeated(s, i) && second(s, word, i+1, -1, lang) != NONE) return MIXED
            val swap = swap(s, i, word, i)
            if (!swap && !neighbor(s[i], word[i], lang)) return NONE
            val other = second(s, word, i + if (swap) 2 else 1, 0, lang)
            return when {
                other == NONE -> NONE
                delta != 0 -> MIXED
                swap && other == SWAPS -> SWAPS
                else -> NEIGHBORS
            }
        }
    }
}

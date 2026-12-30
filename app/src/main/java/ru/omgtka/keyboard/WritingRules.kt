package ru.omgtka.keyboard

import java.util.Locale

/** A change to an exact tail of the text before the cursor. No arbitrary search in the draft. */
internal object WritingRules {
    data class Edit(val original: String, val replacement: String, val automatic: Boolean)
    private val pronoun = setOf("i", "i'm", "i'll", "i'd", "i've")

    // Called on the dictionary worker, off the first space on the main thread.
    fun prepare() {
        CityNames.replacement("москва", "")
        PersonNames.matches("иван", "")
        EnglishProperNames.replacement("john", "")
    }

    /** A completion inserts a single new word. Never rewrite the preceding
     * words unless the strip explicitly shows the entire phrase. */
    fun completion(value: String, language: String, before: String, saved: Set<String>): String {
        if (value.length !in 3..35 || !value[0].isLowerCase() || value in saved ||
            value.any { it.isUpperCase() } || language != "ru" && language != "en") return value
        if (!startsToken(before, before.length)) return value
        return proper(value, language, before) ?: value
    }

    // Quotes or brackets must open a new token, not part of a URL or identifier.
    private fun startsToken(text: String, start: Int): Boolean {
        var index = start
        while (index > 0 && text[index - 1] in "«“\"([{‘") index--
        return index == 0 || text[index - 1].isWhitespace()
    }

    // Single names, and complete listed place names of at most three words.
    // Looking for the longest match first avoids "нижний Новгород".
    fun edit(
        before: String, language: String,
        personal: Set<String> = emptySet(), shortcuts: Set<String> = emptySet()
    ): Edit? {
        if (before.lastOrNull()?.isLetter() != true || language != "ru" && language != "en") return null
        var start = before.length
        if (language == "en") {
            val pos = TextUnits.wordStart(before, start, maxOf(0, start - 5))
            if (start - pos in 1..4 && before[pos] == 'i' && startsToken(before, pos)) {
                val raw = before.substring(pos)
                val key = raw.replace('’', '\'')
                if (key in pronoun && key !in personal && raw !in shortcuts && key !in shortcuts)
                    return Edit(raw, "I" + raw.drop(1), true)
            }
        }
        var best: Edit? = null
        for (size in 1..3) {
            val end = start
            while (start > 0) {
                val c = before[start - 1]
                if (c != '-' && !c.isLetter()) break
                if (before.length - start >= 54) return best
                start--
            }
            if (start == end || before[start] == '-' || before[end - 1] == '-') break
            if (!startsToken(before, start)) break
            val raw = before.substring(start)
            val lower = raw.lowercase(Locale.ROOT)
            if (personal.isNotEmpty() || shortcuts.isNotEmpty()) {
                val part = before.substring(start, end)
                if (part.lowercase(Locale.ROOT) in personal || part in shortcuts || raw in shortcuts) break
                if ('-' in part && part.split('-').any { it.lowercase(Locale.ROOT) in personal || it in shortcuts }) break
            }
            if (size == 2 && language == "ru") {
                val hyphenated = RussianHyphens.separated[lower]
                if (hyphenated != null && (raw == lower || raw == lower.replaceFirstChar { it.uppercaseChar() })) {
                    // A detached "то" could be a demonstrative. Only join an unmistakable particle by default.
                    val confident = lower.endsWith(" нибудь") || lower == "из за" || lower == "из под" ||
                        (lower.startsWith("по ") && (lower.endsWith("ски") || lower.endsWith("цки")))
                    best = Edit(raw, if (raw.first().isUpperCase()) hyphenated.replaceFirstChar { it.uppercaseChar() }
                        else hyphenated, confident)
                }
            }
            if (lower.length >= 3 && lower.length == raw.length) {
                val capital = proper(lower, language, before.substring(maxOf(0, start - 100), start))
                // No case folding of initials, acronyms or a user's own mixed case.
                if (capital != null && raw != capital && capital.length == raw.length &&
                    raw.indices.all { i -> raw[i] == lower[i] || raw[i] == capital[i] || raw[i] == ' ' && capital[i] == '-' }) {
                    best = Edit(raw, capital, true)
                }
            }
            if (size == 3 || start < 2 || before[start - 1] != ' ' || !before[start - 2].isLetter()) break
            start--
        }
        return best
    }

    private fun proper(lower: String, language: String, before: String): String? {
        if (language == "en") return EnglishProperNames.replacement(lower, before)
        val city = CityNames.replacement(lower, before)
        if (city != null) {
            if (' ' in city) {
                // Restore hyphens only when that complete spelling is also in the place index.
                CityNames.replacement(lower.replace(' ', '-'), before)?.let { return it }
            }
            return city
        }
        if (' ' in lower) return null
        return when {
            PersonNames.matches(lower, before) -> lower.replaceFirstChar { it.uppercaseChar() }
            lower == "анна-мария" -> "Анна-Мария"
            else -> null
        }
    }
}

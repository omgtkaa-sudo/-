package ru.omgtka.keyboard

/** Voluntary completions only. No history, editor references or learning. */
internal object PhrasePrediction {
    private const val MAX_WORDS = 4
    private val russian by lazy { russianPhrases() }
    private val english by lazy { englishPhrases() }

    fun predict(before: String, lang: String, model: ContextLanguageModel?): List<String> {
        if (lang != "ru" && lang != "en") return emptyList()
        val window = suffix(before, lang) ?: return emptyList()
        val words = window.words
        val phrases = if (words.isEmpty()) null else when (lang) {
            "ru" -> russian
            else -> english
        }
        val rule = phrases?.lookup(words, lang)
        val grammatical = if (phrases != null && (rule == null || words.last() == "на" || words.last() == "в")) {
            PhrasePredictionGrammar.contextual(words, lang, phrases)
        } else null
        val candidates = when {
            grammatical != null -> grammatical
            rule != null -> {
                val options = rule.choices
                val frequent = if (rule.openPair && model != null) {
                    model.commonContinuation(words[words.size - 2] + " " + words.last(), lang)
                } else null
                if (frequent != null && frequent !in options && frequent != words.last() &&
                    SuggestedWords.allowUnsolicited(frequent)) {
                    listOf(options[0], options[1], frequent)
                } else options
            }
            model != null -> model.ranked(if (words.size <= 2) words else words.takeLast(2), lang)
                .map { it.word }.ifEmpty {
                    if (window.switched) emptyList() else PhrasePredictionBackoff.forWords(words, lang)
                }
            words.isNotEmpty() -> NextWords.prior(words.last(), lang)
            else -> emptyList()
        }
        val verbExpected = lang == "en" && PhrasePredictionGrammar.needsVerb(words)
        val skipGreeting = rule == null && words.size > 1
        val result = ArrayList<String>(3)
        for (candidate in candidates) {
            val key = ContextLanguageModel.normalize(candidate)
            if (key == words.lastOrNull() || !SuggestedWords.allowUnsolicited(key)) continue
            if (verbExpected && !PhrasePredictionGrammar.canFollowAuxiliary(key)) continue
            if (skipGreeting && PhrasePredictionGrammar.greetingOnly(words.last(), key)) continue
            val word = render(candidate, before, lang)
            if (word !in result) result.add(word)
            if (result.size == 3) break
        }
        return result
    }

    private fun render(candidate: String, before: String, lang: String): String {
        if (lang == "en") {
            if (candidate.startsWith("i'") || candidate in weekdays) {
                return candidate.replaceFirstChar { it.uppercaseChar() }
            }
        }
        return ContextLanguageModel.render(candidate, before, lang)
    }
    private val weekdays = setOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

    // Keep a short contiguous stretch of the current sentence. An invalid
    // last token (URL, handle, number, etc.) is different from a fresh start.
    private data class Window(val words: List<String>, val switched: Boolean)

    private fun suffix(before: String, lang: String): Window? {
        val words = ArrayList<String>(MAX_WORDS)
        var switched = false
        val limit = maxOf(0, before.length - 192)
        var end = before.length
        while (end > limit && words.size < MAX_WORDS) {
            while (end > limit && before[end - 1] in " \u00a0\u202f") end--
            if (end > limit && before[end - 1] == ',' && end < before.length) {
                // Only connect a short request to its complement. Never
                // carry an unrelated question across a comma.
                if (words.isNotEmpty()) {
                    val lead = TextUnits.wordStart(before, end - 1, limit)
                    val previous = ContextLanguageModel.normalize(before.substring(lead, end - 1))
                    if (previous !in requestStarters) break
                }
                end--
            }
            if (end <= limit) break
            var start = TextUnits.wordStart(before, end, limit)
            if (start == end || start == limit && limit != 0 || end - start > 40) break
            // A hyphen is part of a word here only in a recognized
            // particle. Keep rejecting identifiers and paths.
            if (lang == "ru" && words.size == 1 && words[0] == "не" && start > limit &&
                before[start - 1] in "-‑") {
                start = TextUnits.wordStart(before, start - 1, limit)
                if (start == limit && limit != 0 || end - start > 20) break
            }
            var boundary = start
            while (boundary > limit && before[boundary - 1] in "«“‘\"'([{") boundary--
            if (boundary > 0 && !before[boundary - 1].isWhitespace()) break
            val token = ContextLanguageModel.normalize(before.substring(start, end)).replace('‑', '-')
            val valid = if (lang == "ru") token.all { it in 'а'..'я' || it == 'ё' } || token in hyphenatedParticles
                else token.all { it in 'a'..'z' || it == '\'' }
            if (!valid) {
                switched = words.size == 1
                break
            }
            words.add(token)
            if (boundary != start) break
            end = start
        }
        if (words.isEmpty() && !TextUnits.sentenceStart(before)) return null
        words.reverse()
        return Window(words, switched)
    }

    internal val hyphenatedParticles = setOf("всё-таки", "все-таки", "почему-то")
    private val requestStarters = setOf(
        "подскажи", "подскажите", "скажи", "скажите", "скинь", "пришли", "пришлите",
        "отправь", "позвони", "напиши", "please"
    )
}

/** A more specific ending wins. Closed phrases can have just one natural continuation. */
internal class PhraseTable {
    data class Rule(val choices: List<String>, val openPair: Boolean)
    private val continuations = HashMap<String, Rule>()

    fun after(vararg phrases: String, choices: String) {
        val words = choices.split(' ')
        for (phrase in phrases) {
            val openPair = words.size == 3 && phrase.count { it == ' ' } == 1
            continuations[phrase.replace('ё', 'е')] = Rule(words, openPair)
        }
    }

    fun lookup(words: List<String>, language: String): Rule? {
        var key = ""
        var best: Rule? = null
        for (i in words.indices.reversed()) {
            val word = if (language == "ru") words[i].replace('ё', 'е') else words[i]
            key = if (key.isEmpty()) word else "$word $key"
            if (i == words.lastIndex && words.size > 1 && word in greetings) continue
            continuations[key]?.let { best = it }
        }
        return best
    }

    private val greetings = setOf("good", "happy", "всего", "добрый", "хорошего", "приятного", "спокойной")
}

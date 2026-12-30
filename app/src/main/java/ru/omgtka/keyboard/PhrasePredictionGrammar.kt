package ru.omgtka.keyboard

/** Match grammatical roles before backing off to the last word alone. */
internal object PhrasePredictionGrammar {
    private val subjects = setOf("я", "ты", "он", "она", "мы", "вы", "они")
    private val particles = setOf(
        "больше", "уже", "ещё", "еще", "тоже", "ведь", "всё", "все", "совсем", "почти", "давно",
        "никогда", "точно", "пока", "вообще", "же", "просто", "даже", "сейчас", "правда", "никак",
        "практически", "сегодня", "завтра", "опять", "снова"
    ) + PhrasePrediction.hyphenatedParticles
    private val motion = setOf(
        "иду", "идёшь", "идёт", "идём", "идёте", "идут", "шёл", "шла", "шли",
        "еду", "едешь", "едет", "едем", "едете", "едут", "ехал", "ехала", "ехали",
        "пойду", "пойдёшь", "пойдёт", "пойдём", "пойдёте", "пойдут", "пошёл", "пошла", "пошли",
        "поеду", "поедешь", "поедет", "поедем", "поедете", "поедут", "поехал", "поехала", "поехали",
        "заеду", "заедем", "заехал", "заехала", "сходим", "съезжу", "съездим", "зайду", "зайдём",
        "бегу", "побегу", "спешу", "тороплюсь", "собираюсь", "лечу", "полетим",
        "идти", "пойти", "сходить", "ехать", "поехать", "заехать", "съездить", "зайти", "приеду",
        "езжай", "езжайте", "ходи", "ходите", "пойди", "пойдёмте", "иди", "идите", "сходи", "сходите"
    ).mapTo(HashSet()) { it.replace('ё', 'е') }
    private val afterTime = setOf("буду", "приеду", "заеду", "позвоню", "встретимся", "напишу", "сегодня", "завтра", "сразу", "можно", "только")
    private val present = setOf("живу", "живём", "живем", "работаю", "работаем", "нахожусь", "находимся", "сижу", "остались")
    private val time = setOf("договорились", "запланирована", "запланировано", "назначена", "назначено", "перенесли", "переносим", "записался", "записалась")
    private val verbs = setOf("do", "does", "did", "may", "might", "must", "can", "could", "should", "would", "will", "shall")
    private val negatives = setOf(
        "don't", "doesn't", "didn't", "mightn't", "mustn't", "can't", "cannot", "couldn't", "shouldn't",
        "wouldn't", "won't", "shan't"
    )
    private val invalidAfterAuxiliary = setOf(
        "a", "an", "the", "of", "by", "to", "my", "his", "their", "your", "our", "i", "he", "she", "they", "we",
        "was", "were", "is", "are", "has", "had", "been", "being", "from", "for", "in", "on", "at", "will", "can"
    )

    fun contextual(words: List<String>, language: String, phrases: PhraseTable): List<String>? {
        if (language != "ru" || words.size < 2) return null
        val last = words.last()
        val previous = words[words.lastIndex - 1]
        if (last == "не" && words.size >= 3 && previous == "и" && words[words.lastIndex - 2] == "так") {
            return when (words.first()) {
                "мы", "они", "вы" -> listOf("смогли", "успели", "решили")
                "он" -> listOf("смог", "успел", "решил")
                "она" -> listOf("смогла", "успела", "решила")
                "я", "ты" -> listOf("смог", "смогла")
                else -> listOf("получилось", "удалось", "вышло")
            }
        }
        val beforePrevious = words.getOrNull(words.lastIndex - 2)
        if (last == "не" && (previous in particles ||
                previous == "равно" && (beforePrevious == "всё" || beforePrevious == "все"))) {
            var start = words.lastIndex - 1
            if (previous == "равно") start--
            while (start >= 0 && words[start] in particles) start--
            if (start >= 0 && words[start] in subjects) {
                return phrases.lookup(listOf(words[start], "не"), "ru")?.choices
            }
        }
        if (last == "на" && previous in time) return listOf("завтра", "сегодня", "утро")
        if (last == "после" && previous in afterTime) return listOf("работы", "обеда", "встречи")
        if (last == "в" && previous in present) return listOf("городе", "офисе", "центре")
        if (last != "на" && last != "в" && last != "к") return null
        val verb = if (beforePrevious != null && previous in particles) beforePrevious else previous
        if (verb.replace('ё', 'е') !in motion) return null
        if (last == "к") return listOf("тебе", "вам", "нему")
        return phrases.lookup(listOf("еду", last), "ru")?.choices
    }

    fun needsVerb(words: List<String>): Boolean {
        if (words.size < 2) return false
        val previous = words[words.lastIndex - 1]
        if (words.last() == "not") return previous in verbs
        if (words.last() !in negatives) return false
        // "Why didn't you" and "Couldn't we" are complete inversions.
        return previous !in questionWords
    }

    fun greetingOnly(last: String, word: String): Boolean = when (last) {
        "good" -> word == "morning" || word == "night" || word == "luck"
        "добрый" -> word == "день" || word == "вечер"
        "спокойной" -> word == "ночи"
        else -> false
    }

    private val questionWords = setOf("why", "how", "what", "when", "where", "who", "which")

    fun canFollowAuxiliary(word: String) = word !in invalidAfterAuxiliary
}

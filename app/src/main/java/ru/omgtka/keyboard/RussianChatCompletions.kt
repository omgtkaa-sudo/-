package ru.omgtka.keyboard

/** Supplement casual forms underrepresented in the offline frequency list.
 * The alternatives are offered only on the candidate strip. In particular,
 * another valid noun or inflection must never trigger automatic replacement.
 */
internal object RussianChatCompletions {
    // Informal spellings often carry tone. Offer their full form without
    // marking or silently replacing them, even in the active T9 mode.
    private val informal = mapOf(
        "ченить" to "что-нибудь", "чёнить" to "что-нибудь", "чонить" to "что-нибудь",
        "седня" to "сегодня", "сёдня" to "сегодня", "щас" to "сейчас", "щаз" to "сейчас",
        "ваще" to "вообще", "ващще" to "вообще", "ничо" to "ничего", "ничё" to "ничего",
        "чота" to "что-то", "чёто" to "что-то", "скока" to "сколько",
        "спс" to "спасибо", "пжл" to "пожалуйста", "пжлст" to "пожалуйста",
        "плиз" to "пожалуйста", "кста" to "кстати", "чтоль" to "что ли", "штоль" to "что ли",
        "собстно" to "собственно", "ессно" to "естественно", "естессно" to "естественно"
    )
    fun fullForm(word: String) = informal[word]

    private val byPrefix = mapOf(
        "лай" to listOf("лайк", "лайки", "лайков", "лайкнуть", "лайкнул", "лайкнула"),
        "скр" to listOf("скрин", "скриншот", "скрины", "скриншоты"),
        "сти" to listOf("стикер", "стикеры", "стикеров"),
        "реп" to listOf("репост", "репосты", "репостов"),
        "стр" to listOf("стрим", "стримы", "стримить"),
        "рил" to listOf("рилс", "рилсы", "рилсов"),
        "вид" to listOf("видос", "видосы", "видосов"),
        "мем" to listOf("мем", "мемы", "мемов")
    )
    private val repeated = setOf("ставил", "ставила", "ставили", "ставят", "ставлю", "ставим", "ставьте")
    private val counted = setOf("много", "мало", "сколько", "столько", "несколько", "больше", "меньше")

    fun suggest(text: String, before: String): List<String> {
        if (text.length !in 3..10) return emptyList()
        val candidates = byPrefix[text.take(3)] ?: return emptyList()
        // Avoid suppressing high-frequency words such as "страна" and "видел".
        if (text.length == 3 && text != "лай" && text != "рил" && text != "мем") return emptyList()
        if (text.startsWith("лай") && text in listOf("лай", "лайк", "лайка", "лайки", "лайков")) {
            val preferred = when (TextUnits.previousPlainWord(before)) {
                in repeated -> "лайки"
                in counted -> "лайков"
                else -> null
            }
            if (preferred != null && preferred != text) return listOf(preferred)
        }
        return candidates.filter { it.length > text.length && it.startsWith(text) }
    }
}

package ru.omgtka.keyboard

/** Supplement casual forms underrepresented in the offline frequency list.
 * The alternatives are offered only on the candidate strip. In particular,
 * another valid noun or inflection must never trigger automatic replacement.
 */
internal object RussianChatCompletions {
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
            val preferred = when (TextUnits.wordBefore(before.trimEnd()).lowercase()) {
                in repeated -> "лайки"
                in counted -> "лайков"
                else -> null
            }
            if (preferred != null && preferred != text) return listOf(preferred)
        }
        return candidates.filter { it.length > text.length && it.startsWith(text) }
    }
}

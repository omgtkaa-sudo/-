package ru.omgtka.keyboard

/**
 * The small corpus omits most rare words. For an unseen word, offer only
 * function words or everyday collocations justified by its form or its
 * left-hand context. Do not copy any part of the editor into a suggestion.
 */
internal object PhrasePredictionBackoff {
    private val ruPrepositions = setOf("в", "во", "к", "на", "о", "об", "с", "со", "для", "от", "по", "из", "до", "после")
    private val enDeterminers = setOf("a", "an", "the", "my", "our", "your", "their", "his", "her", "this", "that")
    private val enAuxiliaries = setOf("was", "is", "were", "are", "been", "be", "being")
    private val enPersons = setOf("i", "you", "he", "she", "we", "they", "it")

    fun forWords(words: List<String>, language: String): List<String> {
        val word = words.lastOrNull() ?: return emptyList()
        if (word.length !in 3..26 || word.any { !it.isLetter() }) return emptyList()
        val vowels = if (language == "ru") "аеёиоуыэюя" else "aeiouy"
        // Avoid flooding the strip after acronyms, repeated keys or obvious
        // random input. The spelling checker remains in charge of misspellings.
        if (word.none { it in vowels } || word.all { it in vowels }) return emptyList()
        var repeat = 1
        var consonants = 0
        for (index in word.indices) {
            if (index > 0) repeat = if (word[index] == word[index - 1]) repeat + 1 else 1
            consonants = if (word[index] in vowels) 0 else consonants + 1
            if (repeat >= 3 || consonants >= 6) return emptyList()
        }
        val previous = words.getOrNull(words.size - 2)
        return if (language == "ru") russian(previous, word) else english(previous, word)
    }

    private fun russian(previous: String?, word: String): List<String> = when {
        previous in ruPrepositions && looksAdjectival(word) -> emptyList()
        previous in ruPrepositions -> listOf("и", "с", "на")
        word.endsWith("ться") || word.endsWith("ется") || word.endsWith("лся") || word.endsWith("лась") ->
            listOf("с", "в", "на")
        word.endsWith("ть") || word.endsWith("ти") -> listOf("в", "на", "с")
        word.endsWith("ешь") || word.endsWith("ишь") -> listOf("ли", "в", "что")
        word.endsWith("ал") || word.endsWith("ил") || word.endsWith("ала") || word.endsWith("ила") ->
            listOf("в", "что", "на")
        word.endsWith("ет") || word.endsWith("ют") || word.endsWith("ит") || word.endsWith("ут") ->
            listOf("в", "на", "и")
        word.endsWith("но") -> listOf("и", "не", "в")
        looksAdjectival(word) -> emptyList()
        else -> listOf("и", "в", "на")
    }

    private fun looksAdjectival(word: String) = word.length > 4 && (
        word.endsWith("ый") || word.endsWith("ая") || word.endsWith("ую") || word.endsWith("ые") ||
            word.endsWith("ого") || word.endsWith("его") || word.endsWith("ной") || word.endsWith("ном"))

    private fun english(previous: String?, word: String): List<String> = when {
        word.endsWith("ing") -> listOf("the", "to", "a")
        word.endsWith("ed") && previous in enAuxiliaries -> listOf("by", "in", "to")
        word.endsWith("ed") || previous in enPersons -> listOf("to", "the", "a")
        word.endsWith("ly") -> listOf("to", "in", "the")
        word.endsWith('s') && !word.endsWith("ss") -> listOf("and", "of", "are")
        previous in enDeterminers || word.endsWith("tion") || word.endsWith("ment") || word.endsWith("ity") ->
            listOf("of", "is", "and")
        else -> listOf("and", "in", "to")
    }
}

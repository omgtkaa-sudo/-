package ru.omgtka.keyboard

/** Entries are added only by an explicit action. Never learn in the background. */
internal object PersonalWords {
    fun allowed(raw: String): Boolean {
        if (raw.length !in 2..32 || TextUnits.wordBefore(raw) != raw) return false
        val s = ContextLanguageModel.normalize(raw)
        return s.all { it in 'a'..'z' || it=='\'' } || s.all { it in 'а'..'я' || it=='ё' }
    }

    fun parse(text: String): Set<String>? {
        val entries = linkedSetOf<String>()
        for (line in text.lineSequence()) {
            val word = line.trim()
            if (word.isEmpty()) continue
            if (!allowed(word)) return null
            entries.add(ContextLanguageModel.normalize(word))
        }
        return entries
    }
}

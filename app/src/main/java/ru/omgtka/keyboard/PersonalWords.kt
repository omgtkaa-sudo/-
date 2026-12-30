package ru.omgtka.keyboard

/** Entries are added only by an explicit action. Never learn in the background. */
internal object PersonalWords {
    fun allowed(raw: String): Boolean {
        if (raw.length !in 2..32 || TextUnits.wordBefore(raw) != raw) return false
        val s = ContextLanguageModel.normalize(raw)
        return s.all { it in 'a'..'z' || it=='\'' } || s.all { it in 'а'..'я' || it=='ё' }
    }


    const val FORMS = "personalForms"

    /** Only explicit additions or a saved dictionary edit create a display form.
     * Earlier protection-only lists continue to work until the user edits them.
     * If spellings differ only in case, preserve the first spelling in the list. */
    fun spellings(text:String):Set<String> {
        val unique=linkedMapOf<String,String>()
        for(line in text.lineSequence()){
            val word=line.trim()
            if(allowed(word))unique.putIfAbsent(ContextLanguageModel.normalize(word),word)
        }
        return unique.values.toSet()
    }

    fun display(saved:Set<String>,forms:Set<String>):String {
        val byKey=forms.associateBy(ContextLanguageModel::normalize)
        return saved.sorted().joinToString("\n"){byKey[it]?:it}
    }

    /** At most one voluntary offer from a word explicitly saved by the user.
     * Run on the dictionary worker. No context or selections are stored here. */
    fun completion(prefix:String,lang:String,saved:Set<String>,forms:Set<String>):String? {
        if(prefix.length !in 3..31 || saved.isEmpty() || forms.isEmpty())return null
        val key=ContextLanguageModel.normalize(prefix)
        if(key in saved || key.any{!it.isLetter()})return null
        if(when(lang){
                "ru"->!key.all{it in 'а'..'я'||it=='ё'}
                "en"->!key.all{it in 'a'..'z'}
                else->true
            })return null
        var best:String?=null
        for(form in forms){
            if(form.length<=prefix.length || form.length>32 || !form.startsWith(prefix,true))continue
            val lower=ContextLanguageModel.normalize(form)
            if(lower !in saved || !allowed(form))continue
            if(prefix.any{it.isUpperCase()} && prefix!=prefix.uppercase() &&
                prefix.drop(1).any{it.isUpperCase()} && !form.startsWith(prefix))continue
            if(best==null || form.length<best.length || form.length==best.length && form<best)best=form
        }
        val value=best?:return null
        return when{
            prefix==prefix.uppercase()->value.uppercase()
            value[0].isLowerCase() && value.drop(1).any{it.isUpperCase()}->value
            prefix.first().isUpperCase()->value.replaceFirstChar{it.uppercaseChar()}
            else->value
        }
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

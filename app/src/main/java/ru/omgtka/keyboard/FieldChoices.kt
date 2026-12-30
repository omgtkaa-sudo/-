package ru.omgtka.keyboard

/**
 * Bounded, immutable feedback for one visible text field. The only inputs are
 * explicit taps and confirmed undo operations. No text preceding the cursor,
 * editor identity, sentences or persistent storage. A preference can promote
 * an existing choice or demote an automatic correction, never invent a rewrite.
 */
internal class FieldChoices private constructor(
    private val preferred:List<Pick>,
    private val declined:List<Decline>
) {
    internal data class Pick(val language:String,val nextWord:Boolean,val menu:List<String>,val chosen:String)
    private data class Decline(val language:String,val original:String,val replacement:String,val count:Int)

    companion object {
        val EMPTY=FieldChoices(emptyList(),emptyList())
        private const val LIMIT=24
        private fun word(value:String,lang:String):String? {
            if(value.length !in 1..32)return null
            val lower=ContextLanguageModel.normalize(value)
            if(lang=="ru"){
                if(!lower.all{it in 'а'..'я' || it=='ё'})return null
            }else if(lang=="en"){
                if(!lower.all{it in 'a'..'z' || it=='\''} || lower.first()=='\'' || lower.last()=='\'')return null
            }else return null
            return lower
        }
        private fun menu(language:String,options:List<String>):List<String>?{
            if(options.size !in 2..3)return null
            val keys=options.map{word(it,language)?:return null}.distinct().sorted()
            return keys.takeIf{it.size==options.size}
        }
        fun pick(language:String,nextWord:Boolean,options:List<String>,value:String):Pick?{
            if(value !in options)return null
            val keys=menu(language,options)?:return null
            return Pick(language,nextWord,keys,word(value,language)?:return null)
        }
    }

    /** Ranking only changes within the same menu, including its language and purpose. */
    fun rank(language:String,nextWord:Boolean,options:List<String>):List<String>{
        if(preferred.isEmpty())return options
        val keys=menu(language,options)?:return options
        val p=preferred.firstOrNull{it.language==language && it.nextWord==nextWord && it.menu==keys}?:return options
        val index=options.indexOfFirst{word(it,language)==p.chosen}
        if(index<=0)return options
        return options.toMutableList().apply{add(0,removeAt(index))}
    }

    fun prefer(choice:Pick):FieldChoices {
        if(preferred.firstOrNull()==choice)return this
        val rest=preferred.filterNot{
            it.language==choice.language && it.nextWord==choice.nextWord && it.menu==choice.menu
        }
        return FieldChoices((listOf(choice)+rest).take(LIMIT),declined)
    }

    fun remove(choice:Pick):FieldChoices = if(choice !in preferred)this
        else FieldChoices(preferred-choice,declined)

    fun declinedTwice(lang:String,raw:String,replacement:String):Boolean {
        if(declined.isEmpty())return false
        val a=word(raw,lang)?:return false
        val b=word(replacement,lang)?:return false
        return declined.any{it.language==lang && it.original==a && it.replacement==b && it.count>=2}
    }

    fun decline(lang:String,raw:String,replacement:String):FieldChoices{
        val a=word(raw,lang)?:return this
        val b=word(replacement,lang)?:return this
        // Structural rules (names, hyphens, layout, spacing and acronyms)
        // are independent of spelling choices.
        if(a==b || a.length<3 || b.length<3 || raw.drop(1).any{it.isUpperCase()} ||
            replacement.drop(1).any{it.isUpperCase()})return this
        val old=declined.firstOrNull{it.language==lang && it.original==a && it.replacement==b}
        if(old?.count==2)return this
        val entry=Decline(lang,a,b,if(old==null)1 else 2)
        return FieldChoices(preferred,(listOf(entry)+declined.filterNot{it==old}).take(LIMIT))
    }

    fun accept(lang:String,raw:String,replacement:String):FieldChoices{
        if(declined.isEmpty())return this
        val a=word(raw,lang)?:return this
        val b=word(replacement,lang)?:return this
        val keep=declined.filterNot{it.language==lang && it.original==a && it.replacement==b}
        return if(keep.size==declined.size)this else FieldChoices(preferred,keep)
    }
}

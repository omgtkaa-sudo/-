package ru.omgtka.keyboard

/** Avoid unsolicited adult language in public word suggestions.
 * Never remove user input. Do not hide personal shortcuts the user explicitly saved.
 */
internal object SuggestedWords {
    private val exact = setOf(
        "сука","суки","суку","сукой","сучка","сучки","мудак","мудила","гандон","пидор","пидоры",
        "пидорас","шлюха","шлюхи","долбоеб","долбоёб","ебать","ебал","ёбаный","ебаный",
        "порно","porn","ass","dick","dicks",
        "cock","cocks","whore","nigger","niggers","slut","sluts","cunt","cunts","bastard","asshole"
    )
    private val roots = listOf("хуй","хуе","хуё","хуя","хуи","бляд","блять","ебан","ёбан","пизд","ебат",
        "fuck","motherfuck","shit","bullshit","bitch","asshole","pornograph")
    fun allow(normalized:String) = !BuildConfig.STORE_EDITION || allowUnsolicited(normalized)

    // Proactive predictions from a public corpus have no typed prefix.
    // This filter is never applied to a user's own words or shortcuts.
    fun allowUnsolicited(normalized:String):Boolean {
        if(normalized.length<3)return true
        if(normalized in exact)return false
        return roots.none{normalized.startsWith(it)}
    }
}

package ru.omgtka.keyboard

import android.content.res.AssetManager
import kotlin.math.abs
import kotlin.math.ln

/** Existing on/off switch stays independent of how readily a correction is accepted. */
enum class T9Level(val id: String) {
    CAREFUL("careful"), BALANCED("balanced"), ACTIVE("active");
    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

internal data class TypingAdvice(
    val automatic: String? = null,
    val alternatives: List<String> = emptyList(),
    val recognized: Boolean = false,
    val changedLayout: Boolean = false
)

/** The desktop letter correspondence is useful for accidental QWERTY/ЙЦУКЕН input.
 * A real word in the current language always wins, and identifiers are not converted.
 */
internal object WrongLayout {
    private const val EN = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
    private const val RU = "йцукенгшщзхъфывапролджэячсмитьбю"
    fun convert(word: String, language: String): String? {
        val source = if (language=="en") EN else RU
        val target = if (language=="en") RU else EN
        val result = CharArray(word.length)
        for (i in word.indices) {
            val p = source.indexOf(word[i])
            if (p < 0 || !target[p].isLetter()) return null
            result[i] = target[p]
        }
        return String(result)
    }
}

/** Keep the small typo lists available while the main lexicon is indexing. */
internal object CommonCorrections {
    private val cache=java.util.concurrent.ConcurrentHashMap<String,Map<String,String>>()
    fun table(assets:AssetManager,language:String):Map<String,String> = cache.computeIfAbsent(language){
        assets.open("t9/common-$language.tsv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.associate {
                it.substringBefore('\t') to it.substringAfter('\t')
            }
        }
    }
    fun input(raw:String,lang:String,before:String):String? {
        if(raw.length !in 3..24 || lang!="ru" && lang!="en") return null
        val s=ContextLanguageModel.normalize(raw)
        val title = raw.first().isUpperCase()
        if (title && (!TextUnits.sentenceStart(before.trimEnd('«','“','(','[','"','‘')) ||
                raw.replace('’','\'') != s.replaceFirstChar{it.titlecase()})) return null
        if (!CorrectionPolicy.permits(if(title)s else raw,before+s) ||
            !s.all { if(lang=="ru")it in 'а'..'я'||it=='ё' else it in 'a'..'z'||it=='\'' }) return null
        return s
    }
    fun lookup(assets:AssetManager,raw:String,lang:String,before:String):TypingAdvice {
        val key=input(raw,lang,before) ?: return TypingAdvice()
        val hit=table(assets,lang)[key] ?: return TypingAdvice()
        val value=Lexicon.caseLike(hit,raw)
        return TypingAdvice(value,listOf(value))
    }
}

/** Scores only dictionary hits. Edit confidence and completion length are separate. */
internal class TypingAssistant(
    assets: AssetManager,
    private val context: ContextLanguageModel,
    private val frequencies: Map<String,Map<String,Long>>
) {
    private class Vocabulary(assets: AssetManager, language: String) {
        val valid = CompactDictionary(assets, "valid-$language", language=="ru")
        val targets = CompactDictionary(assets, "targets-$language", language=="ru")
        val fixes = CommonCorrections.table(assets,language)
        val phone = assets.open("t9/extra-$language.txt").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.toSet()
        }
    }

    private val ru = Vocabulary(assets, "ru")
    private val en = Vocabulary(assets, "en")
    private fun vocab(lang: String) = if (lang=="ru") ru else en

    fun recognized(s: String, lang: String): Boolean {
        val words = vocab(lang)
        return s !in words.fixes && (frequencies[lang]?.containsKey(s)==true || words.valid[s] and 1 != 0)
    }

    fun exception(s: String, lang: String) = vocab(lang).fixes[s]

    private enum class Kind(val bonus: Double) {
        SWAP(2.35), REPEAT(1.95), NEAR(1.52), SOUND(1.30),
        DROPPED(0.90), EXTRA(0.48), OTHER(0.0), DOUBLE(-2.10)
    }
    private data class Match(val word: String, val weight: Int, val kind: Kind, val score: Double)

    private fun neighbor(a: Char,b: Char,lang: String): Boolean {
        val rows=if(lang=="ru") RU_ROWS else EN_ROWS
        val y = rows.indexOfFirst { a in it }
        val z = rows.indexOfFirst { b in it }
        if (y<0 || z<0 || abs(y-z)>1) return false
        val x1 = rows[y].indexOf(a) + (rows[0].length-rows[y].length)*.5
        val x2 = rows[z].indexOf(b) + (rows[0].length-rows[z].length)*.5
        return abs(x1-x2) <= 1.0
    }

    private fun kind(s: String,word: String,lang: String): Kind {
        var i=0
        while (i<minOf(s.length,word.length) && s[i]==word[i]) i++
        if (s.length==word.length) {
            if (i<s.lastIndex && s[i]==word[i+1] && s[i+1]==word[i]) return Kind.SWAP
            val a=s[i]; val b=word[i]
            if (neighbor(a,b,lang)) return Kind.NEAR
            if (lang=="ru" && CONFUSIONS.any { a in it && b in it }) return Kind.SOUND
            return Kind.OTHER
        }
        val longer = if (s.length>word.length) s else word
        if (i>0 && longer[i]==longer[i-1]) return Kind.REPEAT
        if (s.length<word.length) return Kind.DROPPED
        return if ((i>0 && neighbor(s[i],s[i-1],lang)) ||
            (i<s.lastIndex && neighbor(s[i],s[i+1],lang))) Kind.NEAR else Kind.EXTRA
    }

    private fun rank(
        s: String, lang: String, before: String, words: Vocabulary,
        candidates: Map<String,Int>, two: Boolean
    ): List<Match> {
        if (candidates.isEmpty()) return emptyList()
        val support = if (before.isBlank()) emptyList() else context.ranked(before,lang)
        return candidates.map { (word,weight) ->
            val kind = if(two) Kind.DOUBLE else kind(s,word,lang)
            val contextScore = support.firstOrNull { it.word==word }?.score ?: 0.0
            val lexical = ln(1.0+weight)*.62
            val contextual = ln(1.0+contextScore*90.0).coerceAtMost(2.6)
            val score = lexical + kind.bonus + contextual +
                (if (word in words.phone) .45 else 0.0) +
                (if (word.first()==s.first()) .30 else 0.0) +
                (if (word.last()==s.last()) .12 else 0.0)
            Match(word,weight,kind,score)
        }.sortedWith(compareByDescending<Match> { it.score }.thenBy { it.word })
    }

    /** Confidence depends on ambiguity, kind, word length and competing words, not only frequency. */
    private fun accept(
        s: String, lang: String, title: Boolean, level: T9Level, choices: List<Match>
    ): Boolean {
        val best = choices.firstOrNull() ?: return false
        val length = s.length
        val margin = choices.getOrNull(1)?.let { best.score-it.score } ?: Double.POSITIVE_INFINITY
        if (best.word.length<3 || s in SUGGEST_ONLY || best.word in NO_AUTOMATIC_TARGETS) return false
        if (length==3) return best.kind==Kind.SWAP && best.weight>1000000 && margin>1.0
        val cautious = level==T9Level.CAREFUL
        val active = level==T9Level.ACTIVE
        if (best.kind==Kind.DOUBLE) {
            return !cautious && (!title || active) && length>=(if(active) 8 else 9) &&
                best.weight >= (if(active) 500 else 3000) && margin>2.0 &&
                best.word.first()==s.first() && best.word.last()==s.last()
        }
        // A proper name missing from the dictionaries should not routinely turn into a common noun.
        if (title && best.kind!=Kind.SWAP && best.kind!=Kind.REPEAT) {
            if (length<5 || (length==5 && best.weight<4500)) return false
            if (best.word.first()!=s.first() && best.kind!=Kind.NEAR && best.kind!=Kind.SOUND) return false
        }
        val threshold = when (best.kind) {
            Kind.SWAP -> if (length>=6) 25 else 450
            Kind.REPEAT -> if (length>=6) 45 else 700
            Kind.NEAR -> if (length>=6) 90 else 1900
            Kind.SOUND -> if (length>=6) 100 else 1800
            Kind.DROPPED -> if (length>=6) 100 else 2000
            Kind.EXTRA -> if (length>=6) 200 else 4500
            else -> if (length>=7) 250 else 6000
        }
        val factor = (if(cautious) 6.0 else if(active) .38 else 1.0) *
            (if(title && best.kind!=Kind.SWAP && best.kind!=Kind.REPEAT) 1.8 else 1.0) *
            (if(lang=="en") 1.25 else 1.0)
        if (best.weight<threshold*factor) return false
        val wantedGap = when (best.kind) {
            Kind.SWAP -> .44
            Kind.REPEAT -> .70
            Kind.NEAR,Kind.SOUND -> 1.02
            Kind.DROPPED -> 1.14
            else -> 1.42
        } + (if(length<=5) .50 else 0.0) + (if(cautious) .85 else if(active) -.35 else 0.0)
        if (margin<wantedGap) return false
        if (length==4 && best.kind !in SHORT_OK && !active) return false
        if (!active && best.word.length<length && (s.startsWith("не") || s.startsWith("в") || s.startsWith("на")) &&
            best.word==s.drop(1)) return false
        if (length<=5 && best.kind==Kind.OTHER && !active) return false
        if (length<=6 && best.kind==Kind.EXTRA && best.word.length<length && !active) return false
        return true
    }

    fun analyze(
        raw: String, lang: String, before: String,
        level: T9Level = T9Level.BALANCED, layout: Boolean = true
    ): TypingAdvice {
        val s=CommonCorrections.input(raw,lang,before) ?: return TypingAdvice()
        val title=raw.first().isUpperCase()
        val words = vocab(lang)
        fun rendered(value: String) = Lexicon.caseLike(value,raw)
        words.fixes[s]?.let {
            val value=rendered(it)
            return TypingAdvice(value,listOf(value))
        }
        if (recognized(s,lang) || words.valid[s] and 2 != 0) return TypingAdvice(recognized=true)
        if (s in KEEP_LITERAL || s.contains('\'') || s.indices.any { i->i>=2 && s[i]==s[i-1] && s[i]==s[i-2] }) {
            return TypingAdvice(recognized=true)
        }
        if (layout && s.length>=4) {
            val other = if(lang=="ru") en else ru
            val swapped = WrongLayout.convert(s,lang)
            if (swapped!=null) {
                val weight = other.targets[swapped]
                if (weight>=80 && SuggestedWords.allow(swapped)) {
                    val candidate=rendered(swapped)
                    val auto = level!=T9Level.CAREFUL && s.length>=5 && weight>=
                        (if (level==T9Level.ACTIVE) 180 else 750)
                    return TypingAdvice(if(auto) candidate else null,listOf(candidate),changedLayout=true)
                }
            }
        }
        val single=words.targets.neighbors(s)
        val two=single.isEmpty() && s.length>=7
        val candidates=if(two) words.targets.twoEdits(s) else single
        val choices=rank(s,lang,before,words,candidates,two)
        // A filtered first choice must never cause the runner-up to be auto-accepted.
        val values=choices.asSequence().filter{SuggestedWords.allow(it.word)}.take(3).map{rendered(it.word)}.toList()
        val accepted=if(accept(s,lang,title,level,choices)&&SuggestedWords.allow(choices.first().word)) rendered(choices.first().word) else null
        return TypingAdvice(accepted,values)
    }

    companion object {
        private val RU_ROWS = listOf("йцукенгшщзх","фывапролджэ","ячсмитьбю")
        private val EN_ROWS = listOf("qwertyuiop","asdfghjkl","zxcvbnm")
        private val CONFUSIONS = listOf("ао","иеэ","иы","её","сз","шщ","жш","тд","бп","фв","гк","ью","яа","ьъ","цт")
        private val SHORT_OK = setOf(Kind.SWAP,Kind.REPEAT,Kind.NEAR)
        private val SUGGEST_ONLY = setOf("hellp","danil","данил","данила","ксюша","вообщем","погда","терь","паути","рисунко","какава","perple","reciet")
        private val KEEP_LITERAL = setOf("pavel","misha","dima","kseniya","sasha","samsung","omgtka","kotlin",
            "android","iphone","github","openai","telegram","instagram","whatsapp","яндекс","телега","гугл","самсунг",
            "вконтакте","вконтакт","вотсап","ютуб","инстаграм","тикток","айпад","рилс","смайлик","чатик","мессенджер","разруливать","встречке","встречка","фильмец","геномов",
            "плиз","прив","щас","спс","окей","спасибки","ага","лол","мда","пжл","кста","здарова","приветы","имхо","норм","пон")
        private val NO_AUTOMATIC_TARGETS = setOf("убить","fuck","shit","bitch","dick","хуй","блядь","блять","сука","пизда")
    }
}

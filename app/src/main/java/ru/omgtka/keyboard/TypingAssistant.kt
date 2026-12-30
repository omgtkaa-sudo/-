package ru.omgtka.keyboard

import android.content.res.AssetManager
import ru.omgtka.keyboard.TypoPattern.Companion.neighbor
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
    // Inflected forms share the same spelling error. Do not repair an
    // arbitrary prefix of an unfinished word.
    private val frequentForms by lazy {
        buildMap {
            for (ending in "я у ешь ёшь ет ёт ем ём ете ёте ут и ите ётся ется утся".split(' ')) {
                put("прийд"+ending, "прид"+ending)
            }
            for (ending in "о а у ом е".split(' ')) {
                put("колличеств"+ending, "количеств"+ending)
                put("количест"+ending, "количеств"+ending)
            }
            for (ending in "ий ая ее ие его ему ей их им ими ем ую".split(' ')) {
                put("следущ"+ending, "следующ"+ending)
                put("будующ"+ending, "будущ"+ending)
            }
            // Preserve the tense and person instead of picking a more
            // frequent neighboring verb. Only complete forms are eligible.
            for (ending in "ть й йте л ла ли ло ю ешь ет ем ете ют на но ны нный нная нное нные".split(' ')) {
                put("здела"+ending,"сдела"+ending)
            }
            for (ending in "ть л ла ло ли в".split(' ')) {
                put("зависи"+ending,"зависе"+ending)
                put("пробыва"+ending,"пробова"+ending)
                put("попробыва"+ending,"попробова"+ending)
            }
            for (prefix in "при по у за про до пере подо ото обо на во со".split(' ')) {
                put(prefix+"шол",prefix+"шёл")
            }
            put("вышол","вышел")
            put("людми","людьми")
            put("разьве","разве")
            put("оффициально","официально")
            put("рассчет","расчет")
            put("рассчёт","расчёт")
        }
    }
    fun table(assets:AssetManager,language:String):Map<String,String> = cache.computeIfAbsent(language){
        val entries=assets.open("t9/common-$language.tsv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.associate {
                it.substringBefore('\t') to it.substringAfter('\t')
            }
        }
        if(language=="ru") RussianSpacing.joined + RussianHyphens.joined + frequentForms + entries else entries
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
    fun lookup(assets:AssetManager,raw:String,lang:String,before:String,level:T9Level=T9Level.BALANCED):TypingAdvice {
        val key=input(raw,lang,before) ?: return TypingAdvice()
        val hit=table(assets,lang)[key]
        // A fast first phrase can arrive while the full dictionary is still
        // loading. Keep this tiny subset in sync with the normal ranker in tests.
        if (hit==null) {
            if(lang=="ru")RussianChatCompletions.fullForm(key)?.let {
                return TypingAdvice(alternatives=listOf(Lexicon.caseLike(it,raw)),recognized=true)
            }
            if(lang!="ru" || raw!=key) return TypingAdvice()
            val phrase=when(TextUnits.previousPlainWord(before)){
                "не" -> when(key){"нало"->"надо";"бцду"->"буду";else->null}
                "уже","даже" -> "стало".takeIf{key=="ствло"}
                else -> null
            } ?: return TypingAdvice()
            return TypingAdvice(phrase.takeUnless{level==T9Level.CAREFUL},listOf(phrase))
        }
        val value=Lexicon.caseLike(hit,raw)
        return TypingAdvice(value,listOf(value))
    }
}

/** Scores only dictionary hits. Edit confidence and completion length are separate. */
internal class TypingAssistant(
    assets: AssetManager,
    private val context: ContextLanguageModel,
    private val frequencies: Map<String,Map<String,Long>>,
    private val russianPrefixes: Map<String,List<Lexicon.Word>> = emptyMap()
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

    /** A missing case form is not evidence that the author meant a different noun.
     * Check the stem against the full dictionary, including low-frequency entries.
     * These inferred forms never become replacement candidates for another word.
     */
    private fun russianForm(s: String): Boolean {
        if (s.length < 5) return false
        fun known(base: String) = ru.valid[base] and 1 != 0 || base in KEEP_LITERAL
        return when {
            s.endsWith("ится") -> known(s.dropLast(2) + "ься")
            s.endsWith("инги") || s.endsWith("инга") || s.endsWith("ингу") -> known(s.dropLast(1))
            s.endsWith("ний") || s.endsWith("ния") || s.endsWith("нию") ||
                s.endsWith("нии") -> known(s.dropLast(1) + "е")
            s.endsWith("нием") || s.endsWith("ниям") || s.endsWith("ниях") ->
                known(s.dropLast(2) + "е")
            s.endsWith("ниями") -> known(s.dropLast(3) + "е")
            s.length>=7 && s.endsWith("ами") -> known(s.dropLast(3))
            s.length>=7 && (s.endsWith("ах") || s.endsWith("ам")) -> known(s.dropLast(2))
            s.length>=6 && s[s.lastIndex-1] == 'к' && s[s.lastIndex-2]!='к' && s.last() in "ауеи" ->
                known(s.dropLast(2) + "а") || known(s.dropLast(1) + "а")
            s.length>=7 && (s.endsWith("кой") || s.endsWith("кою")) -> known(s.dropLast(3) + "а")
            s.length>=8 && s.startsWith("за") && (s.endsWith("ал") ||
                s.endsWith("ала") || s.endsWith("али")) -> known(s.drop(2))
            else -> false
        }
    }

    // The name index can contain several singular cases but omit plurals
    // and feminine instrumentals. Require corroborating forms, not just
    // a name-like ending. The index uses bit 2 for names, bit 1 for words.
    private fun missingNameForm(s: String): Boolean {
        if (s.length < 5) return false
        if (s.endsWith("ой")) {
            val stem = s.dropLast(2)
            return ru.valid[stem + "а"] == 2 && ru.valid[stem + "у"] == 2 &&
                ru.valid[stem + "е"] and 2 != 0
        }
        val stem = when {
            s.endsWith("ы") -> s.dropLast(1)
            s.endsWith("ых") || s.endsWith("ым") -> s.dropLast(2)
            s.endsWith("ыми") -> s.dropLast(3)
            else -> return false
        }
        return stem.length >= 5 && stem.takeLast(2) in SURNAME_ENDINGS &&
            ru.valid[stem] == 2 && ru.valid[stem + "а"] == 2 && ru.valid[stem + "у"] == 2
    }

    // Do not strip or rewrite a plausible case form after a matching
    // preposition. Keep this evidence local to the current sentence.
    private fun governedCase(s: String, before: String): Boolean {
        if (s.length < 6 || before.lastOrNull()?.isWhitespace() != true) return false
        val ending = when {
            s.endsWith("ом") -> 2
            s.endsWith("у") -> 1
            else -> return false
        }
        if (s[s.lastIndex - ending] !in "бвгджзклмнпрстфхцчшщ") return false
        val previous = TextUnits.previousPlainWord(before)
        val prepositions = if (ending == 1) DATIVE_PREPOSITIONS else INSTRUMENTAL_PREPOSITIONS
        return previous in prepositions && ru.valid[s.dropLast(ending)] and 1 != 0
    }

    // There is no frequency prior for this part of the dictionary. Avoid
    // changing a prefix or an inflection on the strength of a single match.
    private fun reliableRareEdit(s: String, candidate: String): Boolean {
        var i=0
        while (i<s.length && i<candidate.length && s[i]==candidate[i]) i++
        return when(kind(s,candidate,"ru")) {
            Kind.SWAP -> i>=2 && i+3<s.length
            Kind.REPEAT -> i>=2 && i<s.lastIndex
            Kind.DROPPED -> i>=3 && i+3<s.length
            else -> false
        }
    }

    fun recognized(s: String, lang: String): Boolean {
        val words = vocab(lang)
        return s !in words.fixes && (frequencies[lang]?.containsKey(s)==true ||
            words.valid[s] and 1 != 0 || s in KEEP_LITERAL ||
            lang == "en" && s in TRANSLITERATED_NAMES || lang == "ru" &&
            (s in CHAT_FORMS || RussianChatCompletions.fullForm(s)!=null || russianForm(s)))
    }

    // The full index contains some colloquial verb endings alongside correct
    // forms. Require an attested, much more common verb, not just a suffix.
    private fun verbEnding(s: String, level: T9Level, title: Boolean): TypingAdvice? {
        if (s.length !in 4..23) return null
        val candidate = when {
            s.endsWith("еш") || s.endsWith("иш") || s.endsWith("ёш") -> s+"ь"
            s.endsWith("ешся") || s.endsWith("ишся") || s.endsWith("ёшся") -> s.dropLast(2)+"ься"
            s.endsWith("ються") || s.endsWith("уться") || s.endsWith("яться") || s.endsWith("аться") ||
                s.endsWith("еться") || s.endsWith("ёться") -> {
                // A valid infinitive must never be guessed from a preceding pronoun.
                if (ru.valid[s] != 0 || s in frequencies["ru"].orEmpty()) return null
                s.dropLast(3)+"ся"
            }
            else -> return null
        }
        val weight=ru.targets[candidate]
        if (weight<30 || (ru.valid[candidate] and 1)==0 || (ru.valid[s] and 2)!=0 ||
            !SuggestedWords.allow(candidate)) return null
        val source=ru.targets[s]
        if ((ru.valid[s] and 1)!=0 && (weight<1000 || weight<100L*maxOf(source,1))) return null
        if (source>0 && weight<30L*source) return null
        val rendered=if(title)candidate.replaceFirstChar{it.uppercaseChar()} else candidate
        // An unattested reflexive with an extra soft sign keeps its person
        // and number. Sentence capitalization adds no ambiguity in this case.
        val extraSoftSign = candidate.length < s.length && source == 0
        val automatic=level!=T9Level.CAREFUL && weight >= (if(title && !extraSoftSign)500 else 100)
        return TypingAdvice(rendered.takeIf{automatic},listOf(rendered))
    }

    // The automatic correction policy treats some lower-case surname collisions as typos.
    // Unknown-word highlighting must still skip every entry from the name index.
    fun protectedSpelling(s:String, lang:String) =
        recognized(s,lang) || vocab(lang).valid[s] and 2 != 0

    fun exception(s: String, lang: String) = vocab(lang).fixes[s]

    private enum class Kind(val bonus: Double) {
        SWAP(2.35), REPEAT(1.95), NEAR(1.52), SOUND(1.30),
        DROPPED(0.90), EXTRA(0.48), OTHER(0.0), DOUBLE(-2.10)
    }
    private data class Match(
        val word: String, val weight: Int, val kind: Kind, val score: Double,
        val supported: Boolean = false, val pattern: TypoPattern = TypoPattern.NONE
    )

    // In a long adjective with a missing vowel, retaining the entire stem and
    // matching another dictionary form is stronger evidence than raw popularity.
    private fun restoresAdjective(s: String, word: String): Boolean {
        if (s.length < 7 || word.length != s.length + 1 || word.last() != s.last()) return false
        val ending = word.takeLast(2)
        if (ending !in ADJECTIVE_ENDINGS || s.dropLast(1) != word.dropLast(2)) return false
        val stem = word.dropLast(2)
        return ru.valid[stem + "ый"] and 1 != 0 || ru.valid[stem + "ий"] and 1 != 0
    }

    // Keep an earlier completion available after adjacent key slips. The prefix
    // buckets are already sorted by frequency. Never search the full vocabulary
    // or use an unfinished completion as an automatic replacement.
    private fun nearCompletion(s: String, top: Match?): String? {
        if (s.length !in 6..16 || top != null && top.kind != Kind.DOUBLE &&
            (top.word.startsWith(s.take(3)) || top.weight >= 3000)) return null
        val bucket = russianPrefixes[s.take(3)] ?: return null
        var best: String? = null
        var score = Double.NEGATIVE_INFINITY
        for (i in 0 until minOf(48,bucket.size)) {
            val (word,weight) = bucket[i]
            if (weight < 500) break
            if (word.length !in s.length..s.length+1 || word == top?.word ||
                word in ru.fixes || !SuggestedWords.allow(word)) continue
            val slips = adjacentSlips(s,word)
            if (slips !in 1..2 || slips+word.length-s.length < 2) continue
            if (top != null && (top.kind != Kind.DOUBLE || top.word.startsWith(s.take(3))) &&
                weight < 3L * top.weight) continue
            val value = ln(weight.toDouble()) - slips - .65*(word.length-s.length)
            if (value > score) {
                best = word
                score = value
            }
        }
        return best
    }

    private fun adjacentSlips(s: String, word: String): Int {
        var slips = 0
        for (i in s.indices) {
            if (s[i] == word[i]) continue
            if (++slips > 2 || !neighbor(s[i],word[i],"ru")) return -1
        }
        return slips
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
        val wordsBefore = TextUnits.plainWordsBefore(before)
        val previous = if (lang=="ru") wordsBefore.lastOrNull().orEmpty() else ""
        val support = if (wordsBefore.isEmpty()) emptyList() else context.ranked(wordsBefore,lang)
        return candidates.map { (word,weight) ->
            val kind = if(two) Kind.DOUBLE else kind(s,word,lang)
            val pattern = if(two) TypoPattern.detect(s, word, lang) else TypoPattern.NONE
            val contextScore = support.firstOrNull { it.word==word }?.score ?: 0.0
            val lexical = ln(1.0+weight)*.62
            // The public model retains only the six most common followers.
            // Give frequent verb forms a second signal after negation, etc.
            val phrase = previous.isNotEmpty() && s.length in 4..6 && kind==Kind.NEAR &&
                word.length==s.length && word.first()==s.first() && word.last()==s.last() &&
                (word in VERBS_AFTER_PARTICLE[previous].orEmpty() || contextScore >= .012)
            val contextual = if (phrase) 2.15 else ln(1.0+contextScore*90.0).coerceAtMost(2.6)
            val inflection = lang == "ru" && kind == Kind.DROPPED && restoresAdjective(s,word)
            // End-of-word changes are often a different grammatical form.
            val patternBoost = when {
                pattern == TypoPattern.NONE || word.first() != s.first() || word.last() != s.last() -> 0.0
                pattern == TypoPattern.NEIGHBORS && !s.regionMatches(0, word, 0, 3) -> pattern.bonus * .5
                else -> pattern.bonus
            }
            val score = lexical + kind.bonus + patternBoost + contextual + (if (inflection) 1.65 else 0.0) +
                (if (word in words.phone) .45 else 0.0) +
                (if (word.first()==s.first()) .30 else 0.0) +
                (if (word.last()==s.last()) .12 else 0.0)
            Match(word,weight,kind,score,phrase,pattern)
        }.sortedWith(compareByDescending<Match> { it.score }.thenBy { it.word })
    }

    /** Confidence depends on ambiguity, kind, word length and competing words, not only frequency. */
    private fun accept(
        s: String, lang: String, title: Boolean, level: T9Level, choices: List<Match>, before: String
    ): Boolean {
        val best = choices.firstOrNull() ?: return false
        val length = s.length
        val margin = choices.getOrNull(1)?.let { best.score-it.score } ?: Double.POSITIVE_INFINITY
        if (best.word.length<3 || s in SUGGEST_ONLY || best.word in NO_AUTOMATIC_TARGETS) return false
        if (length==3) return best.kind==Kind.SWAP && best.weight>1000000 && margin>1.0
        val cautious = level==T9Level.CAREFUL
        val active = level==T9Level.ACTIVE
        // A phrase boost can reorder suggestions, but must not push an
        // ambiguous short word over the careful-mode confidence threshold.
        if (cautious && best.supported && choices.size > 1) return false
        if (lang=="ru" && !cautious && !title) {
            if (best.supported && best.weight>=15000 && margin>=2.4) return true
            // A repeated slip on the same pair of keys inside a long word
            // is much less ambiguous than two arbitrary edits.
            if (best.kind==Kind.DOUBLE && length>=9 && choices.size==1 &&
                best.word.length==length && best.weight>=12 &&
                s.regionMatches(0,best.word,0,3) && best.word.endsWith(s.takeLast(2)) &&
                adjacentSlips(s,best.word)==2 && TextUnits.previousPlainWord(before) in PREPOSITIONS) {
                val first=s.indices.first { s[it]!=best.word[it] }
                val last=s.indices.last { s[it]!=best.word[it] }
                if (s[first]==s[last] && best.word[first]==best.word[last]) return true
            }
        }
        if (best.kind == Kind.DOUBLE)
            return !cautious && acceptPair(s, lang, title, active, choices, margin)
        if (lang == "ru" && !active) {
            // Short chat words and names are easy to turn into unrelated words.
            if (length==4 && best.kind!=Kind.REPEAT &&
                (best.kind!=Kind.SWAP || s.first()!=best.word.first() || best.weight<20000)) return false
            if (length<=6 && s.first()!=best.word.first() && best.kind !in SHORT_OK) return false
            if (length<=6 && s.first()!=best.word.first() && best.kind==Kind.NEAR &&
                (best.weight<1000 || best.word.length!=length)) return false
            // The final consonant may encode a case ending or the start of the
            // next word typed before a space. Never silently erase it.
            if (best.word.length<length && best.kind!=Kind.REPEAT && best.word==s.dropLast(1) &&
                s.last() in "бвгджзийклмнпрстфхцчшщ") return false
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
        val inflected = lang=="ru" && best.kind==Kind.DROPPED && restoresAdjective(s,best.word)
        val strongInternal = lang=="ru" && length>=8 && choices.size==1 &&
            best.word.first()==s.first() && best.word.last()==s.last() &&
            best.kind in STRONG_INTERNAL_EDITS
        val minimum = when {
            inflected -> 20
            strongInternal -> 12
            else -> threshold
        }
        if (best.weight<minimum*factor) return false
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

    // Two changes need evidence beyond popularity. An alternative reachable
    // with two plausible slips is a reason to show both, even if one is rare.
    private fun acceptPair(
        s: String, lang: String, title: Boolean, active: Boolean, choices: List<Match>, margin: Double
    ): Boolean {
        val best = choices.first()
        val word = best.word
        if (margin <= 2.0 || s.first() != word.first() || s.last() != word.last() ||
            s.startsWith(word) || word.startsWith(s)) return false
        val distinctive = best.pattern == TypoPattern.SWAPS || best.pattern == TypoPattern.REPEATS
        if (title && !active && best.pattern != TypoPattern.REPEATS) return false
        for (i in 1 until choices.size) {
            val other = choices[i]
            if (other.weight * 100L >= best.weight && (!distinctive || other.pattern != TypoPattern.NONE))
                return false
        }
        if ((lang != "ru" || active) && s.length >= (if (active) 8 else 9) &&
            best.weight >= (if (active) 500 else 3000)) return true
        if (!s.regionMatches(0, word, 0, 2) && (!distinctive || s.length < 9)) return false
        return when (best.pattern) {
            TypoPattern.SWAPS, TypoPattern.REPEATS -> best.weight >= 80
            TypoPattern.NEIGHBORS -> best.weight >= 300
            TypoPattern.MIXED -> best.weight >= 800
            TypoPattern.OMISSIONS -> best.weight >= 1800 && s.length >= 8 &&
                s.regionMatches(s.length-2, word, word.length-2, 2)
            TypoPattern.NONE -> false
        }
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
        if(lang=="ru"){
            RussianChatCompletions.fullForm(s)?.let {
                return TypingAdvice(alternatives=listOf(rendered(it)),recognized=true)
            }
            verbEnding(s,level,title)?.let {return it}
        }
        if (recognized(s,lang)) return TypingAdvice(recognized=true)
        if (words.valid[s] and 2 != 0) {
            // Some transpositions also occur in the surname-only index. A
            // capitalized name or a valid ordinary word is always preserved.
            if (lang=="ru" && !title && level!=T9Level.CAREFUL && s.length>=5) {
                val swapped = words.targets.frequentInternalSwap(s,50000)
                if (swapped!=null && SuggestedWords.allow(swapped)) return TypingAdvice(swapped,listOf(swapped))
            }
            return TypingAdvice(recognized=true)
        }
        if (lang=="ru" && (missingNameForm(s) || governedCase(s,before))) {
            return TypingAdvice(recognized=true)
        }
        if (s.contains('\'') || s.indices.any { i->i>=2 && s[i]==s[i-1] && s[i]==s[i-2] }) {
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
        if (single.isEmpty() && lang=="ru" && s.length>=8) {
            // The compact frequency index omits rare words. Try a single edit
            // in the complete lexicon before guessing a frequent two-edit word.
            val rare = words.valid.neighbors(s).filterValues { it and 1 != 0 }.keys
                .filter { it !in words.fixes }
            if (rare.isNotEmpty()) {
                val exact = rare.singleOrNull()?.takeIf {
                    !title && level!=T9Level.CAREFUL && it.first()==s.first() && it.last()==s.last() &&
                        it !in NO_AUTOMATIC_TARGETS && s !in SUGGEST_ONLY &&
                        reliableRareEdit(s,it) && SuggestedWords.allow(it)
                }
                return TypingAdvice(exact,rare.filter { SuggestedWords.allow(it) }.take(3).map(::rendered))
            }
        }
        val two=single.isEmpty() && s.length>=7
        val candidates=if(two) words.targets.twoEdits(s) else single
        val choices=rank(s,lang,before,words,candidates,two)
        // Two spellings of the same high-frequency adverb are not competing
        // meanings. A rare transposition can exist in the full index. Require
        // both variants to lead and outweigh every competing form by 1000x.
        if (lang=="ru" && s.length==3 && s.startsWith("ещ") && neighbor(s.last(),'е',lang) &&
            choices.size>=2 && choices[0].word in ADVERB_FORMS && choices[1].word in ADVERB_FORMS &&
            choices.drop(2).all { it.weight*1000L < minOf(choices[0].weight,choices[1].weight) }) {
            val preferred=rendered("ещё")
            return TypingAdvice(preferred.takeUnless { level==T9Level.CAREFUL },listOf(preferred,rendered("еще")))
        }
        // A filtered first choice must never cause the runner-up to be auto-accepted.
        val values=choices.asSequence().filter{SuggestedWords.allow(it.word)}.take(3).map{rendered(it.word)}.toList()
        val accepted=if(accept(s,lang,title,level,choices,before)&&SuggestedWords.allow(choices.first().word)) rendered(choices.first().word) else null
        if (lang=="ru" && accepted==null) {
            val completion=nearCompletion(s,choices.firstOrNull())
            if (completion!=null) return TypingAdvice(alternatives=(listOf(rendered(completion))+values).distinct().take(3))
        }
        return TypingAdvice(accepted,values)
    }

    companion object {
        private val ADVERB_FORMS = setOf("еще","ещё")
        private val SURNAME_ENDINGS = setOf("ов","ев","ёв","ин","ын")
        private val DATIVE_PREPOSITIONS = setOf("к","ко","по")
        private val INSTRUMENTAL_PREPOSITIONS = setOf("с","со","за","над","перед","под","между")
        private val PREPOSITIONS = setOf("на","в","о","об","при","с","по","из","без","для","к","от")
        private val VERBS_AFTER_PARTICLE = mapOf(
            "не" to setOf("буду","будет","будем","хочу","могу","могла","надо","знаю","делай","стали"),
            "даже" to setOf("стал","стала","стало","стали","было","можно","хочу","знаю","видел"),
            "уже" to setOf("стал","стала","стало","стали","было","были","еду","знаю","видел"),
            "сразу" to setOf("стал","стала","стало","стали","видно","понял","сказал"),
            "скоро" to setOf("буду","будет","будем","станет","приду")
        )
        private val CONFUSIONS = listOf("ао","иеэ","иы","её","сз","шщ","жш","тд","бп","фв","гк","ью","яа","ьъ","цт")
        private val SHORT_OK = setOf(Kind.SWAP,Kind.REPEAT,Kind.NEAR)
        private val STRONG_INTERNAL_EDITS = setOf(Kind.SWAP,Kind.REPEAT,Kind.DROPPED)
        private val ADJECTIVE_ENDINGS = setOf("ая","ую","ое","ые","ие","ых","их","ой","ей","ом","ем")
        private val SUGGEST_ONLY = setOf("hellp","danil","данил","данила","ксюша","вообщем","погда","терь","паути","рисунко","какава","perple","reciet")
        // Recognition only. Neither a transliteration nor an inflection of a
        // colloquial noun should become a replacement target for another word.
        private val TRANSLITERATED_NAMES = setOf(
            "daniil", "danila", "dmitri", "dmitrii", "dmitriy", "dmitry", "aleksandr", "aleksander",
            "aleksandra", "aleksei", "aleksey", "alexei", "alexey", "andrey", "andrei", "nikolay",
            "nikolai", "sergei", "sergey", "mikhail", "artem", "artyom", "evgeniy", "yevgeny",
            "evgeny", "yuriy", "vasiliy", "vasily", "slavik", "kirill", "maksim", "konstantin",
            "anastasiya", "anastasia", "ekaterina", "katya", "olga", "irina", "ksenia", "mariya",
            "nataliya", "natalya", "sofya", "svetlana", "valeriya", "yuliya", "yulia", "yelena"
        )
        private val CHAT_FORMS = buildSet {
            val masculine = setOf("кавер", "бадлон", "постик", "чатик", "мессенджер", "скрин",
                "скриншот", "дизлайк", "свайп", "рилс", "подкаст", "плейлист", "стикер", "коммент", "виджет")
            val masculineEndings = listOf("", "а", "у", "ом", "е", "ов", "ам", "ами", "ах")
            for (stem in masculine) {
                for (suffix in masculineEndings) add(stem+suffix)
                add(stem + if (stem.endsWith('к')) "и" else "ы")
            }
            val feminineEndings = listOf("а", "у", "е", "ой", "ою", "и", "ам", "ами", "ах")
            for (stem in listOf("заброшк", "личк", "экранк", "аватарк", "подсветк", "раскладк")) {
                for (suffix in feminineEndings) add(stem+suffix)
            }
            addAll(listOf("заброшек", "экранок", "аватарок", "подсветок", "раскладок"))
        }
        private val KEEP_LITERAL = setOf("pavel","misha","dima","kseniya","sasha","samsung","omgtka","kotlin",
            "android","iphone","github","openai","telegram","instagram","whatsapp","яндекс","телега","гугл","самсунг",
            "вконтакте","вконтакт","вотсап","ютуб","инстаграм","тикток","айпад","рилс","смайлик","чатик","мессенджер","разруливать","встречке","встречка","фильмец","геномов",
            "плиз","прив","щас","спс","окей","спасибки","ага","лол","мда","пжл","кста","здарова","приветы","имхо","норм","пон",
            "постинг","стриминг","скрининг","мониторинг","тренинг","подрыхнуть",
            "клава","мейк","пруф","алиас","инет","скрин","коммент","фикс","апдейт","багфикс",
            "террин","террина","террину","террином","террине","террины","терринов",
            "просрать","просрал","просрала","просрали","просру","просрёшь","просрешь","просрем","просрём",
            "чтоль","штоль","чота","чёто","щасик","окейно","крутяк","срач","yall")
        private val NO_AUTOMATIC_TARGETS = setOf("убить","fuck","shit","bitch","dick","хуй","блядь","блять","сука","пизда")
    }
}

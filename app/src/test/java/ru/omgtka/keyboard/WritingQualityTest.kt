package ru.omgtka.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Optional replay of the same word pairs as CorrectionQualityTest, with the writing rules enabled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WritingQualityTest {
    private class Timings {
        private val nanos = ArrayList<Long>()
        fun add(start: Long) { nanos.add(System.nanoTime() - start) }
        fun report(): JSONObject {
            nanos.sort()
            return JSONObject().put("samples", nanos.size)
                .put("p50us", nanos[nanos.size / 2] / 1000.0)
                .put("p95us", nanos[nanos.size * 95 / 100] / 1000.0)
        }
    }

    private class Score {
        var changedClean = 0
        var changedCleanIgnoringCase = 0
        var corrected = 0
        var wrong = 0

        fun observe(clean: Boolean, original: String, actual: String, expected: String) {
            if (actual == original) return
            if (clean) {
                changedClean++
                if (!actual.equals(original, ignoreCase = true)) changedCleanIgnoringCase++
            } else if (actual.equals(expected, ignoreCase = true)) corrected++ else wrong++
        }

        fun report() = JSONObject().put("changedClean", changedClean)
            .put("changedCleanIgnoringCase", changedCleanIgnoringCase)
            .put("corrected", corrected).put("wrong", wrong)
    }

    private class Group {
        val baseline = Score()
        val combined = Score()
        val rules = Timings()
        val dictionary = Timings()
        var clean = 0
        var cleanWithCapitals = 0
        var errors = 0
        var manualOnly = 0
        var multiword = 0
        var requiresContext = 0
        var knownWord = 0
        var lostCorrections = 0
        var gainedCorrections = 0
        val cleanEdits = mutableMapOf<String, Int>()
        val typoEdits = mutableMapOf<String, Int>()
        val examples = sortedMapOf<String, Int>()

        fun report() = JSONObject().put("clean", clean).put("cleanWithCapitals", cleanWithCapitals)
            .put("errors", errors).put("lexiconOnly", baseline.report()).put("combined", combined.report())
            .put("cleanEdits", JSONObject(cleanEdits)).put("typoEdits", JSONObject(typoEdits))
            .put("multiwordRuleEdits", multiword).put("suggestionOnlyRules", manualOnly)
            .put("cleanNamesRequiringContext", requiresContext).put("cleanNamesAlsoKnown", knownWord)
            .put("lostCorrections", lostCorrections).put("gainedCorrections", gainedCorrections)
            .put("writingRulesTime", rules.report()).put("lexiconTime", dictionary.report())
    }

    private fun kind(original: String, result: String): String {
        if (original.equals(result, ignoreCase = true)) return "caseOnly"
        val joined = original.replace(" ", "").replace("-", "")
        val rewritten = result.replace(" ", "").replace("-", "")
        if (joined.equals(rewritten, ignoreCase = true)) {
            if ('-' !in original && '-' !in result) return "spacing"
            return if (joined == rewritten) "hyphen" else "caseAndHyphen"
        }
        return "ordinary"
    }

    private fun replay(group: Group, lexicon: Lexicon, language: String, raw: String, target: String, context: String) {
        val before = context + raw
        val start = System.nanoTime()
        val edit = WritingRules.edit(before, language)
        group.rules.add(start)
        val then = System.nanoTime()
        val lexical = lexicon.correction(raw, language, context)
        group.dictionary.add(then)

        val clean = raw.equals(target, ignoreCase = true)
        if (clean) {
            group.clean++
            if (raw.any { it.isUpperCase() }) group.cleanWithCapitals++
        } else group.errors++
        if (edit != null && !edit.automatic) group.manualOnly++

        // A phrase may include the preceding word(s). Score the full affected
        // suffix, not a city or hyphenated phrase against its final token alone.
        val original = edit?.original ?: raw
        check(before.endsWith(original) && original.endsWith(raw))
        val prefix = original.dropLast(raw.length)
        val expected = prefix + target
        val baseline = prefix + (lexical ?: raw)
        val actual = when {
            edit == null -> baseline
            edit.automatic -> edit.replacement
            else -> original // A suggestion-only rule takes precedence over ordinary T9.
        }
        group.baseline.observe(clean, original, baseline, expected)
        group.combined.observe(clean, original, actual, expected)
        if (!clean) {
            val wasCorrect = baseline.equals(expected, ignoreCase = true)
            val nowCorrect = actual.equals(expected, ignoreCase = true)
            if (wasCorrect && !nowCorrect) group.lostCorrections++
            if (!wasCorrect && nowCorrect) group.gainedCorrections++
        }
        if (actual == original) return
        val type = kind(original, actual)
        val counts = if (clean) group.cleanEdits else group.typoEdits
        counts[type] = counts.getOrDefault(type, 0) + 1
        if (edit == null) return
        if (prefix.isNotEmpty()) group.multiword++
        if (!clean) return

        // These are review signals for possible homonyms, not ground truth.
        val name = type == "caseOnly" || type == "caseAndHyphen"
        val contextual = name && WritingRules.edit(original, language)?.replacement != actual
        val known = name && lexicon.known(raw, language)
        if (contextual) group.requiresContext++
        if (known) group.knownWord++
        // Never export context. A compound contributes only the paired token,
        // even if all the changes were in the preceding words.
        val token = if (prefix.isEmpty()) actual else actual.takeLast(raw.length)
            .takeIf { it.equals(raw, ignoreCase = true) } ?: ""
        val key = listOf(raw, token, type, prefix.isNotEmpty(), contextual, known).joinToString("\t")
        group.examples[key] = group.examples.getOrDefault(key, 0) + 1
    }

    @Test fun replayWritingRulesIfRequested() {
        val label = System.getProperty("keyboard.benchmark").orEmpty()
        if (label.isBlank()) return
        require(label.matches(Regex("[a-zA-Z0-9_-]+")))
        val folder = File(System.getProperty("keyboard.previewDir")!!).parentFile!!
        val lexicon = LexiconCache.get(RuntimeEnvironment.getApplication())
        val results = JSONArray()
        File(folder, "$label-writing-clean.tsv").bufferedWriter().use { out ->
            out.appendLine("split\tlanguage\traw\tresultToken\tkind\tmultiword\trequiresContext\tknown\tcount")
            for (split in System.getProperty("keyboard.benchmarkSplits")!!.split(",")) {
                require(split in listOf("dev", "synthetic", "test"))
                val groups = linkedMapOf<String, Group>()
                File(folder, "quality-$split.tsv").forEachLine { row ->
                    val (lang, raw, target, context) = row.split('\t', limit = 4)
                    replay(groups.getOrPut(lang) { Group() }, lexicon, lang, raw, target, context)
                }
                for ((lang, group) in groups) {
                    results.put(group.report().put("language", lang).put("split", split))
                    group.examples.forEach { (key, n) -> out.appendLine("$split\t$lang\t$key\t$n") }
                }
            }
        }
        File(folder, "$label-writing-report.json").writeText(JSONObject().put("engine", label)
            .put("wordPairCounts", results).toString(2))
    }
}

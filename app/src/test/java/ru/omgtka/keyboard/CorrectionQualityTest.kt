package ru.omgtka.keyboard

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Optional replay, enabled with -PkeyboardBenchmark=LABEL after running
 * tools/prepare-t9-evaluation.py. External samples stay in outputs, never APK assets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class CorrectionQualityTest {
    private class Counts {
        var clean = 0
        var changedClean = 0
        var errors = 0
        var corrected = 0
        var wrong = 0
        var suggested = 0
        val micros = ArrayList<Long>()
        fun data(): JSONObject {
            micros.sort()
            return JSONObject().put("clean", clean).put("changedClean",changedClean)
                .put("errors",errors).put("corrected",corrected).put("wrong",wrong)
                .put("suggestedTop2",suggested)
                .put("p50us",micros[micros.size/2]).put("p95us",micros[micros.size*95/100])
        }
    }

    @Test fun replayPublicWordPairsIfRequested() {
        val label = System.getProperty("keyboard.benchmark").orEmpty()
        if (label.isBlank()) return
        require(label.matches(Regex("[a-zA-Z0-9_-]+")))
        val folder = File(System.getProperty("keyboard.previewDir")!!).parentFile!!
        val start = System.nanoTime()
        val lexicon = LexiconCache.get(RuntimeEnvironment.getApplication())
        val initMs = (System.nanoTime()-start)/1e6
        val results = JSONArray()
        for (split in System.getProperty("keyboard.benchmarkSplits")!!.split(",")) {
            require(split in listOf("dev","synthetic","test"))
            val counts = linkedMapOf<String,Counts>()
            File(folder,"$label-$split-errors.tsv").bufferedWriter().use { errors ->
                File(folder,"quality-$split.tsv").forEachLine { row ->
                    val (lang,raw,target,context) = row.split('\t',limit=4)
                    val group = counts.getOrPut(lang){ Counts() }
                    val then = System.nanoTime()
                    val replacement = lexicon.correction(raw,lang,context)
                    group.micros.add((System.nanoTime()-then)/1000)
                    val misspelled = !raw.equals(target,true)
                    if (!misspelled) {
                        group.clean++
                        if (replacement!=null) group.changedClean++
                    } else {
                        group.errors++
                        if (target.equals(replacement,true)) group.corrected++ else if (replacement!=null) group.wrong++
                        if (lexicon.suggestions(raw,lang,emptySet(),context).any{it.equals(target,true)}) group.suggested++
                    }
                    if (misspelled || replacement!=null) errors.appendLine("$lang\t$raw\t$target\t"+replacement.orEmpty())
                }
            }
            counts.forEach { (lang,stats) ->
                results.put(stats.data().put("language",lang).put("split",split))
            }
        }
        File(folder,"$label-report.json").writeText(JSONObject().put("engine",label)
            .put("initializationOrCacheMs",initMs).put("wordPairCounts",results).toString(2))
    }
}

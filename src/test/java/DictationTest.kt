package dev.gianpaj.quietcue

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DictationTest {
    private val corpus = Corpus(File("src/main/assets/sentences.tsv").readLines())

    @Test fun fixedVocabularySplits() {
        val all = corpus.sentences
        assertEquals(100, all.map { it.text }.toSet().size)
        assertTrue(all.all { it.text.split(' ').size in 2..7 })
        val train = all.filter { it.split == "train" }
        val words = train.flatMap { it.text.lowercase().split(' ') }.toSet()
        assertEquals(80, train.size)
        for (split in listOf("validation","test")) {
            for (kind in listOf("novel","composed")) {
                val items = all.filter { it.split == "$split-$kind" }
                assertEquals(5, items.size)
                for (s in items) assertEquals(s.text, kind == "novel", s.text.lowercase().split(' ').any { it !in words })
            }
        }
    }

    @Test fun independentRounds() {
        val pilot = corpus.prompts("Pilot", 1)
        assertEquals(60, pilot.size)
        assertTrue(pilot.groupingBy { it }.eachCount().values.all { it == 2 })
        assertEquals(pilot, corpus.prompts("Pilot", 1))
        assertNotEquals(pilot, corpus.prompts("Pilot", 2))
        val seen = pilot.map { it.text }.toSet()
        val validation = corpus.prompts("Validation", 1).map { it.text }.toSet()
        val test = corpus.prompts("Test", 1).map { it.text }.toSet()
        assertTrue(validation.intersect(test).isEmpty())
        for (block in listOf(validation,test)) {
            assertEquals(20,block.size)
            assertEquals(10,block.intersect(seen).size)
        }
    }

    private val data = List(200) { i ->
        Sample(i*10*MS, (i/5+1)*50*MS, 3, i==0, DoubleArray(6))
    }
    private fun stats(items: List<Sample>) = takeStats(items, 400*MS, 2000*MS)
    @Test fun contactMarginsAndBatching() {
        val samples = data.mapIndexed { i,s ->
            if (i < 40 || i >= 185) s.copy(v=DoubleArray(6) { 2.0 }) else s
        }
        val summary = stats(samples)
        assertEquals("OK",summary.flag)
        assertEquals(100.0, summary.hz, .0001)
        assertEquals(1850*MS, summary.usableEnd)
        assertEquals(200,samples.size)
    }
    @Test fun rejectInterruptedAndDamagedTakes() {
        assertEquals("Too short",takeStats(data,0,2000*MS).flag)
        assertEquals("Too short",takeStats(data,1600*MS,2000*MS).flag)
        assertEquals("Dropout",stats(data.filterIndexed { i,_ -> i !in 60..85 }).flag)
        assertEquals("Dropout",stats(data.take(90)).flag)
        assertEquals("Dropout",stats(data.mapIndexed { i,s -> s.copy(jump=i==90) }).flag)
        assertEquals("Head motion",stats(data.map { it.copy(v=DoubleArray(6){.5}) }).flag)
    }
}

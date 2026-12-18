package dev.gianpaj.quietcue

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.sin

class PipelineTest {
    // Deterministic test signals exist only in the JVM test source set.
    private fun tone(hz: Double, axis: Int = 5) = List(500) { i ->
        val v = DoubleArray(6)
        if (i in 210..310) v[axis] = .08 * sin(2 * PI * hz * i / 100)
        Sample(i * STEP, i * STEP + MS, 3, false, v)
    }

    @Test fun timingAndDropouts() {
        val samples = tone(12.0)
        assertEquals(100.0, samples.hz(), 0.0001)
        val gapped = samples.filterIndexed { i,_ -> i !in 230..260 }
        assertEquals("Dropout", quality(gapped, 0, 150 * STEP, 400 * STEP))
        assertTrue(grid(gapped).none { it.t in 230 * STEP..260 * STEP })
        assertTrue(detect(gapped).none { it.start < 230 * STEP && it.end > 260 * STEP })
    }

    @Test fun passbandAndRejection() {
        fun amplitude(hz: Double) = rms(grid(tone(hz)).subList(250,300).map { it.band[2] })
        assertEquals(.08 / kotlin.math.sqrt(2.0), amplitude(12.0), .002)
        assertTrue(amplitude(2.0) < .001)
        assertTrue(amplitude(35.0) < .001)
    }

    @Test fun overlappingSnapshotsMatchSinglePass() {
        val samples = tone(12.0)
        val expected = detect(samples).single()
        val p = grid(samples)
        for (batch in listOf(1,5,37,200)) {
            val stream = Segmenter()
            val found = mutableListOf<Segment>()
            var end = 0
            while (end < p.size) {
                end = minOf(end + batch, p.size)
                val view = p.subList(maxOf(0, end - 300), end)
                stream.poll(view, found::add)
                stream.poll(view, found::add)
            }
            val actual = found.single()
            assertEquals(expected.start, actual.start)
            assertEquals(expected.end, actual.end)
            assertEquals(0.0, distance(expected.extract(), actual.extract(), Method.XYZ), 0.0)
        }
    }

    @Test fun templateSelectionExcludesAmbiguousAndTestTrials() {
        val s = detect(tone(12.0)).single()
        val trial = Trial("a",1,"Train","Send",0,150*STEP,400*STEP,"OK")
        fun count(t: Trial, windows: List<Segment>) =
            matchedTemplates(listOf(Example(t,s.extract())),windows).size
        assertEquals(1,count(trial,listOf(s)))
        assertEquals(0,count(trial,emptyList()))
        assertEquals(0,count(trial,listOf(s,s)))
        assertEquals(0,count(trial.copy(cue=s.onset+STEP),listOf(s)))
        assertEquals(0,count(trial.copy(flag="Dropout"),listOf(s)))
        assertEquals(0,count(trial.copy(flag="Head motion"),listOf(s)))
        assertEquals(0,count(trial.copy(role="Test"),listOf(s)))
        assertEquals(0,count(trial.copy(role="Excluded"),listOf(s)))
    }

    @Test fun recognizeTemplatesAndRejectTies() {
        val a = extract(tone(12.0,3),0,150*STEP,400*STEP)!!
        val b = extract(tone(12.0,5),0,150*STEP,400*STEP)!!
        val train = List(4) { i ->
            Example(Trial("train",i,"Train",vocabulary[i/2],0,1,2,"OK"),if(i<2)a else b)
        }
        for (method in Method.entries) {
            assertEquals("Send",Model(train).predict(b,method).label)
            assertEquals(UNKNOWN,Model(train).predict(b.copy(gross=true),method).label)
            assertEquals(UNKNOWN,Model(train.map { it.copy(f=b) }).predict(b,method).label)
        }
    }

    @Test fun exportPreservesRawEventsAndLabels() {
        val dir = Files.createTempDirectory("quietcue").toFile()
        try {
            val store = Store(dir)
            store.begin("Train")
            val samples = tone(12.0)
            samples.forEach(store::add)
            store.log(Trial(store.dir.name,1,"Train","Send",0,150*STEP,400*STEP,"OK"))
            store.finish()
            val out = ByteArrayOutputStream()
            store.export(out)
            val files = mutableMapOf<String,String>()
            ZipInputStream(out.toByteArray().inputStream()).use { z ->
                while (true) {
                    val entry = z.nextEntry ?: break
                    files[entry.name.substringAfter('/')] = String(z.readBytes())
                }
            }
            assertEquals(samples.map { it.csv() },files.getValue("events.csv").trimEnd().lines().drop(1))
            assertTrue(files.getValue("processed.csv").contains("Send,cue,"))
            assertTrue(files.getValue("processed.csv").contains("Send,baseline,"))
            store.mark(1)
            assertTrue(store.trials(store.dir).isEmpty())
        } finally { dir.deleteRecursively() }
    }
}

package dev.gianpaj.quietcue

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun File.saveJson(obj: JSONObject) {
    val atomic = AtomicFile(this)
    val out = atomic.startWrite()
    try {
        out.write(obj.toString(2).toByteArray())
        atomic.finishWrite(out)
    } catch (e: Exception) {
        atomic.failWrite(out)
        throw e
    }
}

class Dictation(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    val corpus = Corpus(app.assets.open("sentences.tsv").bufferedReader().use { it.readLines() })
    private val prefs = app.getSharedPreferences("dictation-v1", 0)
    private val store = Store(File(app.filesDir, "dictation"))
    private val buds = Buds(app, store::add)
    var free by mutableStateOf(false)
    var tap by mutableStateOf(prefs.getBoolean("tap", false))
    var fit by mutableStateOf("Unspecified")
    var program by mutableStateOf(prefs.getString("program", "Pilot")!!)
        private set
    var round by mutableIntStateOf(prefs.getInt("$program-round", 1))
    var position by mutableIntStateOf(prefs.getInt(program, 0))
    var prompts by mutableStateOf(corpus.prompts(program, round))
    var last by mutableStateOf(prefs.getString("$program-last", null))
        private set
    var session by mutableStateOf("")
    var stage by mutableStateOf("Inactive")
    val busy get() = stage != "Inactive"
    var status by mutableStateOf("")
    var message by mutableStateOf("")
    var trace by mutableStateOf(emptyList<Point>())
    var duration by mutableDoubleStateOf(0.0)
    var rate by mutableDoubleStateOf(0.0)
    var draft by mutableStateOf(prefs.getString("draft", null))
    var text by mutableStateOf("")
    private var job: Job? = null
    private var down = 0L
    private var cue = 0L
    private var recording = false
    private var end = 0L
    private var interrupted = false
    private var restored = 0L
    private var meta = JSONObject()

    fun select(name: String) {
        program = name
        prefs.edit().putString("program", program).apply()
        round = prefs.getInt("$program-round", 1)
        position = prefs.getInt(program, 0)
        prompts = corpus.prompts(program, round)
        last = prefs.getString("$program-last", null)
        message = ""
    }
    private fun progress(next: Int, take: String?) {
        position = next
        last = take
        prefs.edit().putInt(program, next).putInt("$program-round", round)
            .putString("$program-last", take).apply()
    }
    fun newRound() {
        round++
        prompts = corpus.prompts(program, round)
        progress(0, null)
        message = ""
    }
    fun skip() {
        progress(position + 1, last)
        message = "Skipped"
    }
    fun retry() {
        val file = store.root.resolve("${last ?: return}/take.json")
        val take = JSONObject(file.readText())
        file.saveJson(take.put("state", "superseded"))
        progress(take.getInt("position"), null)
        message = "Try this sentence again"
    }
    fun begin() {
        session = UUID.randomUUID().toString()
        prefs.edit().putBoolean("tap", tap).apply()
        message = ""
        duration = 0.0
    }
    fun pause() {
        if (recording) finish(true)
        session = ""
        fit = "Unspecified"
    }
    fun close() { pause(); buds.close() }

    fun start() {
        if (busy || session.isEmpty() || (free && draft != null) || (!free && position >= prompts.size)) return
        val sentence = if (free) Sentence("free", "") else prompts[position]
        down = clock()
        cue = 0L
        restored = 0L
        interrupted = false
        duration = 0.0
        rate = 0.0
        trace = emptyList()
        message = ""
        stage = "Preparing"
        status = "Connecting to Pixel Buds"
        meta = JSONObject().put("session", session).put("fit", fit).put("corpus", 1)
            .put("program", if (free) "Free" else program).put("split", sentence.split)
            .put("transcript", sentence.text).put("prediction", JSONObject.NULL)
            .put("correction", JSONObject.NULL).put("interaction", if (tap) "tap" else "hold")
            .put("start_ns", down).put("wall_ms", System.currentTimeMillis()).put("state", "incomplete")
        if (!free) meta.put("round", round).put("position", position)
        try {
            store.begin("Dictation")
            meta.put("take", store.dir.name)
            store.dir.resolve("take.json").saveJson(meta)
        } catch (_: Exception) {
            store.finish()
            stage = "Inactive"
            message = "Cannot save recording. Check storage."
            return
        }
        recording = true
        job = scope.launch {
            var failure: String? = null
            try {
                withTrackerWindow(app) {
                    ensureActive()
                    buds.refresh(app)
                    buds.open()
                    withTimeoutOrNull(4500) {
                        while (store.samples().isEmpty()) {
                            status = buds.checkState(true)
                            delay(50)
                        }
                    }
                }
                restored = clock()
                check(store.samples().isNotEmpty()) { "No motion data. Check both Buds and spatial audio." }
                while (isActive) {
                    val now = clock()
                    val data = store.samples()
                    status = buds.checkState(true)
                    check(status == STREAM) { "Motion interrupted. Try again." }
                    rate = data.takeLast(120).hz()
                    trace = store.snapshot().takeLast(400)
                    if (cue == 0L && data.size >= 10 && data.last().t - data.first().t >= 300 * MS &&
                        now - data.last().t < 150 * MS) {
                        cue = clock()
                        stage = "Capturing"
                    }
                    if (cue != 0L) duration = (now - cue) / 1e9
                    else check(now - down < 12_000 * MS) { "No fresh measurements. Try again." }
                    delay(50)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.message ?: "Connection failed"
            } finally {
                if (recording) stopSensor(true)
                withContext(NonCancellable) {
                    try {
                        save(failure)
                    } catch (_: Exception) {
                        message = "Save failed. Check storage and retry."
                    } finally {
                        stage = "Inactive"
                        trace = emptyList()
                        rate = 0.0
                    }
                }
            }
        }
    }
    private fun stopSensor(cancelled: Boolean) {
        end = clock()
        interrupted = cancelled
        recording = false
        stage = "Processing"
        buds.stop()
        store.finish()
    }
    fun finish(cancelled: Boolean = false) {
        if (!recording) return
        stopSensor(cancelled)
        job?.cancel()
    }
    private suspend fun save(failure: String?) {
        val dir = store.dir
        val stats = withContext(Dispatchers.IO) {
            val raw = store.events(dir)
            val s = takeStats(raw, cue, end)
            val valid = !interrupted && failure == null && s.flag == "OK"
            meta.put("end_ns", end).put("cue_ns", cue).put("analysis_end_ns", s.usableEnd)
                .put("restored_ns", restored).put("events", raw.size).put("raw_hz", raw.hz())
                .put("analysis_hz", s.hz).put("max_gap_ns", s.gap)
                .put("quality", if (interrupted) "Interrupted" else s.flag)
                .put("state", if (!valid) "excluded" else if (free) "draft" else "accepted")
            dir.resolve("take.json").saveJson(meta)
            s
        }
        duration = if (cue == 0L) 0.0 else (end - cue) / 1e9
        message = when {
            failure != null -> failure
            interrupted -> "Interrupted. Try again."
            stats.flag != "OK" -> "${stats.flag}. Retry this sentence."
            free -> {
                draft = dir.name
                prefs.edit().putString("draft", draft).apply()
                "Saved locally · ${stats.hz.f()} Hz"
            }
            else -> {
                progress(position + 1, dir.name)
                "Saved · ${stats.hz.f()} Hz"
            }
        }
    }
    fun label(discard: Boolean) {
        val file = store.root.resolve("${draft ?: return}/take.json")
        val item = JSONObject(file.readText())
        if (!discard) {
            check(text.isNotBlank())
            item.put("transcript", text.trim()).put("correction", text.trim()).put("split", "free-train")
        }
        file.saveJson(item.put("state", if (discard) "excluded" else "accepted"))
        prefs.edit().remove("draft").apply()
        draft = null
        text = ""
        message = if (discard) "Excluded" else "Saved for training"
    }
    fun export(out: java.io.OutputStream) {
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("sentences.tsv"))
            app.assets.open("sentences.tsv").use { it.copyTo(zip) }
            for (dir in store.sessions()) for (name in listOf("events.csv", "take.json")) {
                val file = dir.resolve(name)
                if (file.exists()) {
                    zip.putNextEntry(ZipEntry("${dir.name}/$name"))
                    file.inputStream().use { it.copyTo(zip) }
                }
            }
        }
    }
}

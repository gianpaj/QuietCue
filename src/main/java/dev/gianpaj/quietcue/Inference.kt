package dev.gianpaj.quietcue

import kotlinx.coroutines.*
import java.io.File

class Inference(private val scope: CoroutineScope, val publish: (Prediction) -> Unit) {
    private var job: Job? = null
    private var loading: Job? = null
    private var manualModel = Model(emptyList())
    private var handsFreeModel = Model(emptyList())
    private var segmenter = Segmenter()
    private var generation = 0

    val ready get() = manualModel.ready
    val handsFreeReady get() = handsFreeModel.ready

    fun load(store: Store) {
        loading?.cancel()
        manualModel = Model(emptyList())
        handsFreeModel = Model(emptyList())
        loading = scope.launch {
            val runs = withContext(Dispatchers.IO) { store.loadRuns() }
            manualModel = Model(runs.templates())
            handsFreeModel = Model(runs.flatMap { it.handsFree })
        }
    }

    fun begin() {
        job?.cancel()
        generation++
        segmenter = Segmenter()
    }

    fun poll(points: List<Point>, dir: File) {
        if (!handsFreeReady) return
        segmenter.poll(points) { segment ->
            classify(handsFreeModel, dir, segment.end, segment.start, segment::extract)
        }
    }

    fun manual(dir: File, samples: List<Sample>, t: Trial) {
        classify(manualModel, dir, t.end, t.cue) { extract(samples, t.prep, t.cue, t.end) }
    }

    private fun classify(model: Model, dir: File, end: Long, onset: Long, extract: () -> Features?) {
        val session = generation
        val previous = job
        job = scope.launch {
            previous?.join()
            val result = withContext(Dispatchers.Default) { extract()?.let { model.predict(it) } ?: Prediction() }
            if (session != generation) return@launch
            val p = result.copy(ms = (clock() - onset) / MS)
            val file = File(dir, "decisions.csv")
            if (!file.exists()) file.writeText("end_ns,decision,similarity,alternative,latency_ms,nearest,start_ns\n")
            file.appendText("$end,${p.label},${p.score},${p.alt},${p.ms},${p.nearest},$onset\n")
            publish(p)
        }
    }
}

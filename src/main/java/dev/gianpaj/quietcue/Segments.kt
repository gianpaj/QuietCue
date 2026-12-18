package dev.gianpaj.quietcue

// Cue labels enter only after a segment closes.
const val PRE_TRIGGER = 300 * MS

data class Segment(val baseline: List<Point>, val motion: List<Point>) {
    val start get() = motion.first().t
    val onset get() = start + PRE_TRIGGER
    val end get() = motion.last().t
    fun extract() = features(baseline, motion)
}

class Segmenter {
    private val detector = Detector()
    private val history = ArrayDeque<Point>()

    // Successive live snapshots overlap. Process each new grid point exactly once.
    fun poll(points: List<Point>, emit: (Segment) -> Unit) {
        if (points.isEmpty()) return
        val last = history.lastOrNull()?.t
        if (last == points.last().t) return
        if (last != null && points.last().t < last) history.clear()
        val watermark = history.lastOrNull()?.t ?: Long.MIN_VALUE
        var i = points.lastIndex
        while (i > 0 && points[i - 1].t > watermark) i--
        for (k in i..points.lastIndex) step(points[k])?.let(emit)
    }

    fun step(point: Point): Segment? {
        val previous = history.lastOrNull()
        if (point.reset || previous == null || point.t - previous.t != STEP) {
            history.clear()
            detector.reset()
        }
        history.addLast(point)
        // 1 s baseline plus at most 2.3 s of motion and 300 ms of pre-trigger.
        if (history.size > 400) history.removeFirst()
        if (history.size < 160) return null

        val window = history.takeLast(10)
        val bounds = detector.step(point.t, rms(window.map { it.band[2] }), window.any { it.speed > .65 })
            ?: return null
        val first = history.lastIndex - ((bounds.last - bounds.first) / STEP).toInt()
        if (first < 50 || history.size - first < 40) return null
        return Segment(
            history.subList(maxOf(0, first - 100), first).toList(),
            history.subList(first, history.size).toList()
        )
    }
}

fun detect(events: List<Sample>): List<Segment> = buildList {
    val grid = Grid()
    val detector = Segmenter()
    for (sample in events) grid.add(sample) { point ->
        detector.step(point)?.let { add(it) }
    }
}

fun matchedTemplates(examples: List<Example>, segments: List<Segment>): List<Example> =
    examples.mapNotNull { example ->
        val trial = example.trial
        if (trial.role != "Train" || trial.flag != "OK" || example.f.gross) return@mapNotNull null
        // Allow the complete detected tail in the rest period. Skip ambiguous repeated movements.
        val segment = segments.singleOrNull { it.onset in trial.cue until trial.end }
            ?: return@mapNotNull null
        if (segment.start < trial.prep || segment.end >= trial.end + 1500 * MS) return@mapNotNull null
        Example(trial, segment.extract()).takeUnless { it.f.gross }
    }

package dev.gianpaj.quietcue

import kotlin.random.Random

data class Sentence(val split: String, val text: String)

class Corpus(rows: List<String>) {
    val sentences = rows.map { Sentence(it.substringBefore('\t'), it.substringAfter('\t')) }
    private val train = sentences.filter { it.split == "train" }
    val programs = listOf("Pilot", "Training", "Validation", "Test")
    // Fixed order within each round makes a saved position portable across restarts.
    fun prompts(program: String, round: Int): List<Sentence> {
        val rng = Random(3710 + round)
        return when (program) {
            "Pilot" -> train.take(30).shuffled(rng) + train.take(30).shuffled(rng)
            "Training" -> train.shuffled(rng)
            "Validation", "Test" -> {
                val split = program.lowercase()
                val start = if (split == "validation") 0 else 10
                val seen = train.drop(start).take(10).map { it.copy(split = "$split-seen") }
                (seen + sentences.filter { it.split.startsWith("$split-") }).shuffled(rng)
            }
            else -> error("Unknown program")
        }
    }
}

data class TakeStats(val hz: Double, val gap: Long, val usableEnd: Long, val flag: String)

fun takeStats(raw: List<Sample>, cue: Long, end: Long): TakeStats {
    // Save the entire file. The suggested analysis window excludes button movement.
    val tail = end - 150 * MS
    val data = raw.filter { it.t in cue until tail }
    val gap = data.zipWithNext().maxOfOrNull { (a,b) -> b.t - a.t } ?: 0L
    val flag = when {
        cue == 0L || tail - cue < 400 * MS -> "Too short"
        data.size < 2 || data.hz() < 45 || data.first().t - cue > 100 * MS ||
            tail - data.last().t > 100 * MS || gap > 100 * MS ||
            data.zipWithNext().any { (a,b) -> b.t <= a.t } ||
            data.any { it.jump || it.accuracy <= 0 || it.v.any { v -> !v.isFinite() } } -> "Dropout"
        data.any { (3..5).sumOf { j -> it.v[j]*it.v[j] } > .65*.65 } -> "Head motion"
        else -> "OK"
    }
    return TakeStats(data.hz(), gap, tail, flag)
}

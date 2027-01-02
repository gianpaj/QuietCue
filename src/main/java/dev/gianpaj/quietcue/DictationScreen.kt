package dev.gianpaj.quietcue

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

@Composable
fun DictationScreen(d: Dictation, idleStatus: String) {
    val live = d.stage == "Capturing"
    val active = d.session.isNotEmpty()
    val done = !d.free && d.position >= d.prompts.size
    val editing = d.free && d.draft != null
    var consent by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            exporting = true
            val result = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { d.export(it) } }
            }
            d.message = if (result.isSuccess) "Export complete" else "Export failed"
            exporting = false
        }
    }
    if (consent) AlertDialog(
        onDismissRequest = { consent = false },
        title = { Text("Use Shizuku for this session?") },
        text = { Text("Each recording briefly lets all apps register for head tracking. QuietCue restores the restriction after the first sample. Other listeners can stay connected. Pause to end this session.") },
        confirmButton = { TextButton({ consent = false; d.begin() }) { Text("Begin") } },
        dismissButton = { TextButton({ consent = false }) { Text("Cancel") } }
    )
    Row(fill, horizontalArrangement = Arrangement.SpaceBetween) {
        val status = when {
            d.stage == "Processing" -> "Saving recording"
            d.busy -> d.status
            idleStatus == "Ready" -> "Head tracker available"
            else -> idleStatus
        }
        Text("●  $status", color = if (live) mint else muted, fontSize = 14.sp)
        if (d.rate > 0) Text("${d.rate.f()} Hz", color = mint)
    }
    if (!active && !d.busy) {
        Choices(listOf("Guided Training", "Free Dictation"), if (d.free) 1 else 0) {
            d.free = it == 1
            d.message = ""
        }
    }
    if (editing) {
        CardBox {
            Text("Label this recording", fontSize = 21.sp)
            Hint("No decoder yet. Enter the words you mouthed.")
            OutlinedTextField(d.text, { d.text = it }, fill, label = { Text("Transcript") }, maxLines = 5)
            Action("Save for training", d.text.isNotBlank()) { d.label(false) }
            TextButton({ d.label(true) }) { Text("Exclude recording") }
        }
    } else {
        if (!active && !d.free && !d.busy) {
            Choices(d.corpus.programs, d.corpus.programs.indexOf(d.program)) { d.select(d.corpus.programs[it]) }
        }
        CardBox {
            Row(fill, horizontalArrangement = Arrangement.SpaceBetween) {
                Hint(if (d.free) "Free Dictation" else "${d.program} · ${d.position} / ${d.prompts.size} saved or skipped")
                Text(d.stage, color = if (live) mint else muted, fontSize = 14.sp)
            }
            Text(when {
                done -> "Round complete"
                d.free -> "Choose your own sentence"
                else -> d.prompts[d.position].text
            }, fontSize = 30.sp, lineHeight = 37.sp, fontWeight = FontWeight.Medium)
            if (active && !done) {
                Canvas(fill.height(82.dp)) {
                    val y = size.height / 2
                    drawLine(muted.copy(alpha=.35f), Offset(0f,y),Offset(size.width,y))
                    val trace = d.trace
                    val scale = max(.01, trace.maxOfOrNull { abs(it.band[2]) } ?: 0.0)
                    fun point(i: Int) = Offset(size.width * (400 - trace.size + i) / 400f,
                        y - y * .92f * (trace[i].band[2] / scale).toFloat())
                    for (i in 1 until trace.size) drawLine(mint,point(i-1),point(i),1.5.dp.toPx())
                }
                Row(fill,horizontalArrangement = Arrangement.SpaceBetween) {
                    Hint("Z motion · 8 to 16 Hz")
                    Text("${d.duration.f()} s", color = if (live) mint else muted)
                }
            }
        }
        if (active && !done) {
            Text(when (d.stage) {
                "Preparing" -> "Wait for Capturing. Keep still."
                "Capturing" -> if (d.tap) "Mouth the sentence, then tap Stop." else "Mouth the sentence, then release."
                "Processing" -> "Checking the recording…"
                else -> "Wait for Capturing before you start."
            }, color = if (live) mint else muted)
            if (d.tap) Action(if (d.busy) "Stop" else "Tap to start", d.stage != "Processing") {
                if (d.busy) d.finish() else d.start()
            } else HoldButton(d)
        }
        if (!d.busy && !active && !done) {
            if (!d.free && d.program == "Pilot") Hint("About 10 minutes · 30 sentences twice. Pause anytime.")
            if (d.free) Hint("Add a transcript after recording. No decoder yet.")
            Choices(listOf("Hold", "Tap to toggle"), if (d.tap) 1 else 0) { d.tap = it == 1 }
            Hint("Earbud fit since the last session")
            val fits = listOf("Unspecified", "Same fit", "Reinserted")
            Choices(fits, fits.indexOf(d.fit)) { d.fit = fits[it] }
            Action(if (!d.free && d.position > 0) "Resume session" else "Start session", !exporting) { consent = true }
        }
        if (!d.busy && done && !active) Action("Start another round") { d.newRound() }
    }
    if (d.message.isNotEmpty()) Text(d.message, color = if (d.message.startsWith("Saved")) mint else muted)
    if (!d.busy) {
        Row(fill,horizontalArrangement = Arrangement.SpaceBetween) {
            if (!d.free && d.last != null) TextButton(d::retry) { Text("Retry last") }
            if (!d.free && !done && active) TextButton(d::skip) { Text("Skip") }
            if (active) TextButton(d::pause) { Text("Pause") }
            else TextButton({ create.launch("quietcue-dictation.zip") }, enabled = !exporting) { Text("Export dictation") }
        }
    }
}

@Composable
private fun HoldButton(d: Dictation) {
    Box(fill.height(72.dp).background(if (d.busy) panel else mint, CircleShape)
        .pointerInput(d) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                d.start()
                var released = false
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) {
                            released = true
                            break
                        }
                    }
                } finally {
                    d.finish(!released)
                }
            }
        }, contentAlignment = Alignment.Center) {
        Text(when (d.stage) {
            "Preparing" -> "Keep holding"
            "Capturing" -> "Release to finish"
            "Processing" -> "Processing"
            else -> "Hold to capture"
        }, color = if (d.busy) mint else navy, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

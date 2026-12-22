package com.raulhrn.vox.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raulhrn.vox.audio.MicEngine
import com.raulhrn.vox.audio.Synth
import com.raulhrn.vox.audio.SynthTrack
import com.raulhrn.vox.core.ChordDetector
import com.raulhrn.vox.core.ChordFollower
import com.raulhrn.vox.core.ChordReading
import com.raulhrn.vox.core.Guitar
import com.raulhrn.vox.core.Naming
import com.raulhrn.vox.core.NoteEvent
import com.raulhrn.vox.core.NoteNames
import com.raulhrn.vox.data.Prefs
import com.raulhrn.vox.ui.ChoiceGrid
import com.raulhrn.vox.ui.Header
import com.raulhrn.vox.ui.IconBtn
import com.raulhrn.vox.ui.LevelBar
import com.raulhrn.vox.ui.MicActive
import com.raulhrn.vox.ui.MicGate
import com.raulhrn.vox.ui.Nav
import com.raulhrn.vox.ui.Route
import com.raulhrn.vox.ui.ScreenPadding
import com.raulhrn.vox.ui.Vox
import com.raulhrn.vox.ui.VoxIcons
import com.raulhrn.vox.ui.VoxType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Chords by ear (microphone) and by hand (the guitar neck). */
@Composable
fun ChordsScreen(nav: Nav) {
    Column(Modifier.fillMaxSize().padding(horizontal = ScreenPadding)) {
        Header("Acordes") {
            IconBtn(VoxIcons.Tune, "Ajustes", { nav.push(Route.Settings) })
        }
        ChoiceGrid(
            listOf(true, false),
            columns = 2,
            selected = { it == nav.chordListening },
            label = { if (it) "Reconhecer" else "Calculadora" },
            onSelect = { nav.chordListening = it },
        )
        if (nav.chordListening) {
            MicGate(title = "Preciso ouvir o instrumento") { ListenContent() }
        } else {
            NeckContent(nav.frets)
        }
    }
}

/** The chord symbol, smaller when it is long so it stays on one line. */
@Composable
private fun ChordSymbol(symbol: String?, faded: Boolean, big: Int) {
    val c = Vox.colors
    val length = symbol?.length ?: 1
    val size = if (length <= 3) big else maxOf(30, big * 4 / (length + 1))
    Text(
        symbol ?: "—",
        style = VoxType.display.copy(fontSize = size.sp, lineHeight = (big * 1.1f).sp, letterSpacing = 0.sp),
        color = if (symbol == null || faded) c.faint else c.text,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Time between two analyses of the last third of a second. */
private const val LISTEN_EVERY_MS = 90L

@Composable
private fun ListenContent() {
    val c = Vox.colors
    val naming = Prefs.naming
    MicActive()

    val follower = remember { ChordFollower() }
    var chord by remember { mutableStateOf<ChordFollower.Heard?>(null) }
    var sounding by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val level = remember { mutableFloatStateOf(-100f) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val detector = withContext(Dispatchers.Default) { ChordDetector(MicEngine.ANALYSIS_RATE.toFloat()) }
        val block = FloatArray(detector.windowSize)
        var lastFrame = MicEngine.frames
        while (true) {
            delay(LISTEN_EVERY_MS)
            error = MicEngine.error
            val frame = MicEngine.frames
            if (frame == lastFrame) continue // the microphone is not running
            lastFrame = frame
            val db = MicEngine.latestLevel()
            withContext(Dispatchers.Default) {
                if (MicEngine.copyLatest(block)) detector.detect(block, Prefs.a4)
            }
            follower.update(detector, db, MicEngine.gateDb, System.nanoTime() / 1_000_000)
            chord = follower.current
            sounding = follower.sounding
            version = follower.version
            level.floatValue = db
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val now = chord
            ChordSymbol(now?.symbol, faded = !sounding, big = 104)
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    error != null -> error!!
                    now == null -> "Toque um acorde no violão ou no teclado e deixe soar"
                    else -> now.tones.joinToString("  ·  ") { now.spell(it, naming) }
                },
                style = if (now == null || error != null) VoxType.small else VoxType.heading,
                color = c.muted,
                textAlign = TextAlign.Center,
            )
        }
        val recent = remember(version) { follower.history.takeLast(6) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ÚLTIMOS ACORDES", style = VoxType.caps, color = c.muted, modifier = Modifier.weight(1f))
            if (recent.isNotEmpty()) {
                Text(
                    "limpar",
                    style = VoxType.small,
                    color = c.muted,
                    modifier = Modifier
                        .clickable {
                            follower.clear()
                            version = follower.version
                        }
                        .padding(6.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth().height(32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for ((k, h) in recent.withIndex()) {
                Text(h.symbol, style = VoxType.heading, color = if (k == recent.lastIndex) c.text else c.muted, maxLines = 1)
            }
        }
        Spacer(Modifier.height(10.dp))
        LevelBar({ level.floatValue })
        Spacer(Modifier.height(12.dp))
    }
}

private val FRET_HEIGHT = 54.dp
private val NECK_MARGIN = 26.dp

@Composable
private fun NeckContent(frets: MutableList<Int>) {
    val c = Vox.colors
    val naming = Prefs.naming
    val synth = remember { Synth() }
    DisposableEffect(Unit) { onDispose { synth.stop() } }

    val shape = frets.toList()
    val untouched = shape.all { it == 0 }
    val readings = remember(shape) { if (untouched) emptyList() else Guitar.name(shape) }
    val best = readings.firstOrNull()

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(8.dp))
        ChordSymbol(best?.symbol, faded = false, big = 60)
        Column(Modifier.fillMaxWidth().heightIn(min = 58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (best != null) {
                Text(
                    best.tones.indices.joinToString("   ") { best.spell(best.tones[it], naming) + " (" + best.functions[it] + ")" },
                    style = VoxType.label,
                    color = c.text,
                    textAlign = TextAlign.Center,
                )
            }
            Text(neckDetail(shape, untouched, readings), style = VoxType.small, color = c.muted, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(Guitar.shape(shape), style = VoxType.heading, color = c.muted, modifier = Modifier.weight(1f).padding(start = NECK_MARGIN))
            IconBtn(VoxIcons.Play, "Ouvir acorde", {
                val notes = Guitar.notes(shape)
                if (notes.isNotEmpty()) {
                    synth.a4 = Prefs.a4
                    val strum = notes.mapIndexed { i, m -> NoteEvent(i * 45, 1700 - i * 45, m) }
                    synth.start(listOf(SynthTrack.of(strum, gain = 0.14f, bright = true)), 0f, untilMs = 1900f)
                }
            })
            IconBtn(VoxIcons.Restart, "Limpar o braço", { for (i in frets.indices) frets[i] = 0 })
        }
        StringHeads(shape, best, naming) { string ->
            // An open or fretted string is muted; a muted one sounds open again.
            frets[string] = if (frets[string] == Guitar.MUTED) 0 else Guitar.MUTED
        }
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Neck(shape, best, naming) { string, fret ->
                frets[string] = if (frets[string] == fret) 0 else fret
            }
        }
    }
}

private fun neckDetail(shape: List<Int>, untouched: Boolean, readings: List<ChordReading>): String {
    if (untouched) return "Toque nas casas para desenhar o acorde. Corda sem dedo soa solta; toque no alto dela para abafar (X)."
    val best = readings.firstOrNull()
        ?: return if (Guitar.notes(shape).size < 2) "Um acorde precisa de pelo menos duas notas." else "Essas duas notas ainda não formam um acorde."
    val parts = ArrayList<String>()
    if (best.missing.isNotEmpty()) parts.add("sem a " + best.missing.joinToString(" e a "))
    val others = readings.drop(1).filter { it.cost <= best.cost + 1.6f && it.missing.isEmpty() }.take(2)
    if (others.isNotEmpty()) parts.add("também " + others.joinToString(" ou ") { it.symbol })
    return parts.joinToString("  ·  ")
}

private fun noteName(best: ChordReading?, midi: Int, naming: Naming): String =
    best?.spell(midi % 12, naming) ?: NoteNames.name(midi, naming)

/** Above the nut: X for muted strings, a ring with the note for open ones. */
@Composable
private fun StringHeads(shape: List<Int>, best: ChordReading?, naming: Naming, onToggle: (Int) -> Unit) {
    val c = Vox.colors
    Row(Modifier.fillMaxWidth().padding(start = NECK_MARGIN)) {
        for (s in 0 until Guitar.STRINGS) {
            val fret = shape[s]
            val state = when (fret) {
                Guitar.MUTED -> "abafada"
                0 -> "solta"
                else -> "casa $fret"
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .clickable { onToggle(s) }
                    .semantics { contentDescription = "Corda ${Guitar.STRINGS - s}: $state" },
                contentAlignment = Alignment.Center,
            ) {
                when (fret) {
                    Guitar.MUTED -> Text("X", style = VoxType.heading, color = c.bad)
                    0 -> Box(Modifier.size(34.dp).border(1.5.dp, c.accent, CircleShape), contentAlignment = Alignment.Center) {
                        Text(noteName(best, Guitar.TUNING[s], naming), style = VoxType.small, color = c.text, maxLines = 1)
                    }
                    else -> Text("|", style = VoxType.small, color = c.faint)
                }
            }
        }
    }
}

/** The neck, nut at the top and the 6th string on the left, as in chord diagrams. */
@Composable
private fun Neck(shape: List<Int>, best: ChordReading?, naming: Naming, onTap: (Int, Int) -> Unit) {
    val c = Vox.colors
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val left = NECK_MARGIN.toPx()
            val cell = (size.width - left) / Guitar.STRINGS
            val row = FRET_HEIGHT.toPx()
            val first = left + cell / 2
            val last = size.width - cell / 2
            val edge = 8.dp.toPx()
            drawRect(c.surface, Offset(first - edge, 0f), size.copy(width = last - first + 2 * edge))
            for (f in 1..Guitar.FRETS) {
                val y = f * row
                drawLine(c.faint, Offset(first - edge, y), Offset(last + edge, y), strokeWidth = 1.5.dp.toPx())
                val middle = Offset((first + last) / 2, y - row / 2)
                when (f) {
                    3, 5, 7, 9, 15 -> drawCircle(c.surface2, 7.dp.toPx(), middle)
                    12 -> for (side in intArrayOf(-1, 1)) drawCircle(c.surface2, 7.dp.toPx(), middle.copy(x = middle.x + side * cell))
                }
            }
            for (s in 0 until Guitar.STRINGS) {
                val x = first + s * cell
                val muted = shape[s] == Guitar.MUTED
                drawLine(if (muted) c.line else c.muted, Offset(x, 0f), Offset(x, size.height), strokeWidth = (3f - s * 0.38f).dp.toPx())
            }
            drawLine(c.text, Offset(first - edge, 2.dp.toPx()), Offset(last + edge, 2.dp.toPx()), strokeWidth = 5.dp.toPx())
        }
        Column {
            for (f in 1..Guitar.FRETS) {
                Row(Modifier.fillMaxWidth().height(FRET_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                    Text("$f", style = VoxType.small, color = c.muted, modifier = Modifier.width(NECK_MARGIN))
                    for (s in 0 until Guitar.STRINGS) {
                        val on = shape[s] == f
                        Box(
                            Modifier
                                .weight(1f)
                                .height(FRET_HEIGHT)
                                .clickable { onTap(s, f) }
                                .semantics {
                                    contentDescription = "Corda ${Guitar.STRINGS - s}, casa $f"
                                    selected = on
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) {
                                Box(Modifier.size(42.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) {
                                    Text(noteName(best, Guitar.note(s, f), naming), style = VoxType.label, color = c.onPrimary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

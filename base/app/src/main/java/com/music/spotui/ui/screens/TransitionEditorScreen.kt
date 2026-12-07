/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.MixEdit
import com.music.spotui.data.local.MixEdits
import app.myspoti.engine.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Hands the editor its two songs: a sheet row opens it from the playlist the songs sit in, and the
 * page reads them once. The route carries no arguments, so a page restored after the process was
 * killed has nothing and closes itself instead of showing half an editor.
 */
object TransitionHandoff {
    var a: SongsModel? = null
    var b: SongsModel? = null
    var contextUri: String = ""

    fun open(nav: NavController, a: SongsModel, b: SongsModel?, contextUri: String) {
        this.a = a
        this.b = b
        this.contextUri = contextUri
        nav.navigate("transition")
    }
}

private val Page = Color(0xFF121212)
private val Card = Color(0xFF1A1A1A)
private val CanvasFill = Color(0xFF0D0D0D)
private val Muted = Color(0xFFA8A8A8)
private val Orange = Color(0xFFFF8A3D)
private val Blue = Color(0xFF3D9BFF)
private val Cream = Color(0xFFF1E2C6)
private val GridCyan = Color(0xFF19E0CD)
private val GridYellow = Color(0xFFFFD54A)
private val GridPink = Color(0xFFFF5C8A)
private val Selection = Color(0xFF35DFC6)
private val PlayheadGreen = Color(0xFF3BE477)
private val KeyPink = Color(0xFFD8448C)

/**
 * The transition editor: the two songs of one junction of a playlist, their waveforms, the window
 * the mix runs for and the preset that plays it. It writes one [MixEdit] under the list it was
 * opened from, which the planner reads before it decides (see [com.music.spotui.automix.AutoMix.decide]).
 */
@Composable
fun TransitionEditorScreen(navController: NavHostController) {
    val a = remember { TransitionHandoff.a }
    val b = remember { TransitionHandoff.b }
    val contextUri = remember { TransitionHandoff.contextUri }

    if (a == null) {
        // Restored without its songs (the process was killed): there is nothing to edit here.
        LaunchedEffect(Unit) { navController.popBackStack() }
    } else {
        EditorBody(a, b, contextUri, navController)
    }
}

@Composable
private fun EditorBody(a: SongsModel, b: SongsModel?, contextUri: String, navController: NavHostController) {
    val context = LocalContext.current
    var edit by remember { mutableStateOf(MixEdits.get(contextUri, a.url) ?: MixEdit()) }
    // Every change the listener makes, so the top bar's undo can walk back through them.
    val history = remember { mutableStateListOf<MixEdit>() }
    fun change(next: MixEdit) {
        if (next == edit) return
        history.add(edit)
        edit = next
    }

    var scrub by remember { mutableStateOf(0f) }
    var previewing by remember { mutableStateOf(false) }
    LaunchedEffect(previewing) {
        if (!previewing) return@LaunchedEffect
        for (i in 0..119) {
            scrub = i / 119f
            delay(33)
        }
        previewing = false
        scrub = 0f
    }

    val analysisA by rememberAnalysis(a.url)
    val analysisB by rememberAnalysis(b?.url)
    val bpmA = analysisA?.bpm?.roundToInt()?.takeIf { it in 40..220 }
    val bpmB = analysisB?.bpm?.roundToInt()?.takeIf { it in 40..220 }
    val keyA = analysisA?.key?.takeIf { it >= 0 }?.let { app.myspoti.automix.MixPlanner.camelot(it) }
    val keyB = analysisB?.key?.takeIf { it >= 0 }?.let { app.myspoti.automix.MixPlanner.camelot(it) }

    Column(Modifier.fillMaxSize().background(Page).systemBarsPadding().navigationBarsPadding()) {
        // ── Close · undo · save ──
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp),
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.transition_close), tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { if (history.isNotEmpty()) { edit = history.removeAt(history.lastIndex) } }, enabled = history.isNotEmpty()) {
                Icon(
                    Icons.Outlined.SettingsBackupRestore,
                    contentDescription = stringResource(R.string.transition_undo),
                    tint = if (history.isEmpty()) Color(0xFF5A5A5A) else Color.White,
                )
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(50),
                modifier = Modifier.clickable {
                    MixEdits.set(contextUri, a.url, edit)
                    Toast.makeText(context, context.getString(R.string.transition_saved), Toast.LENGTH_SHORT).show()
                    com.music.spotui.automix.AutoMix.journal("transition ${a.title} → ${b?.title ?: "next"}: ${edit.preset.wire} ${edit.bars} bars")
                    // The pair may be the one being prepared right now: its plan is asked for again.
                    runCatching { com.music.spotui.di.LocalPlayer.autoMixSettingsChanged() }
                    navController.popBackStack()
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.transition_save), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SongRow(a, bpmA, keyA)
            WaveWindow(
                bars = edit.bars,
                curve = edit.curve,
                preset = edit.preset,
                scrub = scrub,
                previewing = previewing,
                analysisA = analysisA,
                analysisB = analysisB,
                seed = a.url,
                onScrub = { scrub = it },
                onTogglePreview = { previewing = !previewing },
                pillText = if (previewing) guessLine(a.title) else stringResource(R.string.transition_preview),
            )
            if (b != null) SongRow(b, bpmB, keyB) else UnknownNextRow()
            Spacer(Modifier.height(6.dp))
            BarsChip(bars = edit.bars, onPick = { change(edit.copy(bars = it)) })
            Spacer(Modifier.height(10.dp))
            PresetsTitle()
            Spacer(Modifier.height(12.dp))
        }

        // The crossfader only means something for Custom: its own row, under the presets it belongs to.
        if (edit.preset == MixEdit.Preset.CUSTOM) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
            ) {
                Text("◐", color = Muted, fontSize = 12.sp)
                Slider(
                    value = edit.curve,
                    onValueChange = { edit = edit.copy(curve = it) },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color(0xFF3A3A3A),
                    ),
                    modifier = Modifier.weight(1f).height(28.dp).padding(horizontal = 8.dp),
                )
                Text("◑", color = Muted, fontSize = 12.sp)
            }
        }
        PresetBar(current = edit.preset, onPick = { preset -> change(edit.copy(preset = preset)) })
    }
}

/** A song of the junction: cover, name, artist, tempo, key and length, as the official page lists it. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SongRow(song: SongsModel, bpm: Int?, key: Pair<Int, Boolean>?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        GlideImage(
            model = song.coverUri,
            contentDescription = "",
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.singer.ifBlank { song.album },
                color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (bpm != null) {
                    Text(stringResource(R.string.transition_bpm, bpm), color = Muted, fontSize = 11.sp)
                    Spacer(Modifier.width(6.dp))
                }
                if (key != null) KeyBadge(key)
            }
            Text(durationLabel(song.durationMs), color = Muted, fontSize = 11.sp)
        }
    }
}

/** The junction's second half when the list ends here (or the page was opened without one). */
@Composable
private fun UnknownNextRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232323)),
            contentAlignment = Alignment.Center,
        ) { Text("?", color = Color(0xFF6E6E6E), fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.transition_next_song), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.transition_next_song_hint), color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun KeyBadge(key: Pair<Int, Boolean>) {
    Text(
        text = "${key.first}${if (key.second) "B" else "A"}",
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(KeyPink)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

/**
 * The window between the two songs: three lanes of their levels (the whole band, the bass and the
 * highs), the bar grids of both songs over them, the selection the mix runs over, the crossfader's
 * two lines and the playhead. Analysed songs show their own bars; a song the analyser has not
 * reached yet shows a shape drawn from its name, marked by the reading line above.
 */
@Composable
private fun WaveWindow(
    bars: Int,
    curve: Float,
    preset: MixEdit.Preset,
    scrub: Float,
    previewing: Boolean,
    analysisA: app.myspoti.automix.TrackAnalysis?,
    analysisB: app.myspoti.automix.TrackAnalysis?,
    seed: String,
    onScrub: (Float) -> Unit,
    onTogglePreview: () -> Unit,
    pillText: String,
) {
    val half = (0.10f + 0.34f * (bars / 16f)).coerceIn(0.12f, 0.44f)
    val left = 0.5f - half
    val right = 0.5f + half
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CanvasFill)
                // Dragging scrubs the window; the pill below plays it through on its own.
                .pointerInput(left, right) {
                    detectTapGestures { p ->
                        val f = (p.x / size.width.toFloat() - left) / (right - left)
                        onScrub(f.coerceIn(0f, 1f))
                    }
                }
                .pointerInput(left, right) {
                    detectDragGestures { change, _ ->
                        val f = (change.position.x / size.width.toFloat() - left) / (right - left)
                        onScrub(f.coerceIn(0f, 1f))
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val laneGap = 4.dp.toPx()
            val laneH = (h - laneGap * 2) / 3f
            val mid = w / 2f
            // Each half reads its own song: the outgoing one's tail, the incoming one's head.
            val tailA = barsOf(analysisA?.barDb, seed, tail = true)
            val tailLowA = barsOf(analysisA?.barLowDb, seed + "l", tail = true)
            val tailHighA = barsOf(analysisA?.barHighDb, seed + "h", tail = true)
            val tailB = barsOf(analysisB?.barDb, seed + "b")
            val tailLowB = barsOf(analysisB?.barLowDb, seed + "bl")
            val tailHighB = barsOf(analysisB?.barHighDb, seed + "bh")

            fun lanes(from: Float, to: Float, main: FloatArray, low: FloatArray, high: FloatArray, color: Color) {
                val step = (to - from) / main.size
                for (i in main.indices) {
                    val x = from + i * step
                    val bw = (step * 0.62f).coerceAtLeast(1.2f)
                    // The lane's bar, then the bass and the highs inside it.
                    for ((lane, values, alpha) in listOf(
                        Triple(0, main, 0.95f), Triple(1, low, 0.85f), Triple(2, high, 0.8f),
                    )) {
                        val v = (values[i] + 50f) / 44f
                        val amp = v.coerceIn(0.05f, 1f) * (laneH - 2.dp.toPx())
                        val top = lane * (laneH + laneGap) + ((laneH - 2.dp.toPx()) - amp)
                        drawRoundRect(
                            color = color.copy(alpha = alpha),
                            topLeft = Offset(x + (step - bw) / 2f, top),
                            size = Size(bw, amp),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * density),
                        )
                    }
                }
                // The grid the bars are locked to, in the three colours the page marks its beats with.
                for (i in main.indices step 4) {
                    val x = from + i * step
                    val grid = when ((i / 4) % 3) { 0 -> GridCyan; 1 -> GridYellow; else -> GridPink }
                    drawLine(grid.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                }
            }

            lanes(0f, mid, tailA, tailLowA, tailHighA, Orange)
            lanes(mid, w, tailB, tailLowB, tailHighB, Blue)

            // The mix window, over both halves.
            drawRoundRect(Selection.copy(alpha = 0.13f), Offset(w * left, 0f), Size(w * (right - left), h))
            drawLine(Selection, Offset(w * left, 0f), Offset(w * left, h), strokeWidth = 2f)
            drawLine(Selection, Offset(w * right, 0f), Offset(w * right, h), strokeWidth = 2f)

            // The crossfader: the outgoing line falling and the incoming one rising, as the plan plays them.
            if (preset == MixEdit.Preset.CUSTOM) {
                val k = 2.0.pow((curve.coerceIn(0f, 1f) * 2.0 - 1.0) * 2.0).toFloat()
                val steps = 40
                var prevOut = Offset(w * left, h)
                var prevIn = Offset(w * left, h)
                for (i in 1..steps) {
                    val t = i.toFloat() / steps
                    val x = w * (left + (right - left) * t)
                    val outY = h - h * cos(PI / 2 * t.toDouble().pow(k.toDouble())).toFloat()
                    val inY = h - h * sin(PI / 2 * t.toDouble().pow(k.toDouble())).toFloat()
                    drawLine(Color.White.copy(alpha = 0.85f), prevOut, Offset(x, outY), strokeWidth = 1.6f * density)
                    drawLine(Cream.copy(alpha = 0.85f), prevIn, Offset(x, inY), strokeWidth = 1.6f * density)
                    prevOut = Offset(x, outY)
                    prevIn = Offset(x, inY)
                }
            }

            // The playhead: where the preview would be playing.
            val px = w * (left + (right - left) * scrub.coerceIn(0f, 1f))
            drawLine(PlayheadGreen, Offset(px, 0f), Offset(px, h), strokeWidth = 2.5f * density)
            drawCircle(PlayheadGreen, radius = 3.5f * density, center = Offset(px, h * 0.5f))
        }

        // The preview pill, over the middle of the window as the official page floats it.
        Surface(
            color = Color(0xFFF5F5F5),
            shape = RoundedCornerShape(50),
            modifier = Modifier.align(Alignment.Center).clickable { onTogglePreview() },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Box(
                    Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1A1A1A)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewing) Box(Modifier.size(6.dp).background(Color.White))
                    else {
                        // A small triangle: the same square, played.
                        Canvas(Modifier.size(7.dp)) {
                            val p = androidx.compose.ui.graphics.Path().apply {
                                moveTo(0f, 0f); lineTo(size.width, size.height / 2f); lineTo(0f, size.height); close()
                            }
                            drawPath(p, Color.White)
                        }
                    }
                }
                Spacer(Modifier.width(7.dp))
                Text(pillText, color = Color(0xFF1A1A1A), fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** The length chip: the window in bars, with its menu. */
@Composable
private fun BarsChip(bars: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box {
            Text(
                text = stringResource(R.string.transition_bars, bars) + "  ▾",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Card)
                    .clickable { open = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                MixEdit.BARS.forEach { n ->
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.transition_bars, n)) },
                        onClick = { open = false; onPick(n) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetsTitle() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(Color(0xFF2A2A2A)))
        Text(
            stringResource(R.string.transition_presets),
            color = Muted, fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        Box(Modifier.weight(1f).height(1.dp).background(Color(0xFF2A2A2A)))
    }
}

/** Custom · Auto · Fade · Rise, as the page's own bar. */
@Composable
private fun PresetBar(current: MixEdit.Preset, onPick: (MixEdit.Preset) -> Unit) {
    val entries = listOf(
        MixEdit.Preset.CUSTOM to stringResource(R.string.transition_preset_custom),
        MixEdit.Preset.AUTO to "✦ " + stringResource(R.string.transition_preset_auto),
        MixEdit.Preset.FADE to stringResource(R.string.transition_preset_fade),
        MixEdit.Preset.RISE to stringResource(R.string.transition_preset_rise),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Card)
            .height(44.dp),
    ) {
        entries.forEachIndexed { i, (preset, label) ->
            if (i > 0) Box(Modifier.width(1.dp).height(44.dp).background(Color(0xFF2C2C2C)))
            val selected = preset == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                    .clickable { onPick(preset) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) Color.White else Muted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A song's analysis, asked for once and waited on while the page is open. */
@Composable
private fun rememberAnalysis(url: String?): State<app.myspoti.automix.TrackAnalysis?> {
    val uri = remember(url) { url?.takeIf { it.isNotBlank() }?.let(Uri::parse) }
    return produceState(initialValue = uri?.let { runCatching { com.music.spotui.automix.AutoMix.analysis(it) }.getOrNull() }, uri) {
        val u = uri ?: return@produceState
        if (value != null) return@produceState
        runCatching { com.music.spotui.automix.AutoMix.request(listOf(u)) {} }
        repeat(80) {
            delay(400)
            value = runCatching { com.music.spotui.automix.AutoMix.analysis(u) }.getOrNull()
            if (value != null) return@produceState
        }
    }
}

/** [bars] of a song, or a shape drawn from its name while the analyser has not reached it. */
private fun barsOf(bars: FloatArray?, seed: String, tail: Boolean = false): FloatArray {
    // The outgoing song reads its ending, the incoming one its start.
    if (bars != null && bars.size >= 8) return bars.copyOf().let { all ->
        if (tail) all.copyOfRange(maxOf(0, all.size - 48), all.size) else all.copyOfRange(0, minOf(all.size, 48))
    }
    var h = 0
    for (c in seed) h = (h * 31 + c.code) and 0x7fffffff
    return FloatArray(32) { i ->
        val s = (h % 97) / 97.0
        (-26f + 16f * sin(i * 0.55 + s * 6.0).toFloat() + 7f * sin(i * 0.19 + s * 3.0).toFloat())
    }
}

private fun guessLine(title: String): String = if (title.length > 18) title.take(17).trimEnd() + "…" else title

private fun durationLabel(ms: Int): String {
    if (ms <= 0) return ""
    val total = ms / 1000
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

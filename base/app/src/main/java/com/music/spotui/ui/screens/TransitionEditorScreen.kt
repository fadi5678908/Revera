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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.music.spotui.data.local.MixLoop
import com.music.spotui.data.local.MixEdits
import app.myspoti.engine.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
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

/**
 * The player's track for [s]: a phone file is played as itself, anything else through the
 * extensions (or its download), as the player would.
 */
private fun trackOf(s: SongsModel): com.music.spotui.data.local.LocalTrack =
    if (s.url.startsWith("file:") || s.url.startsWith("content:")) {
        com.music.spotui.data.local.LocalTrack(
            id = s.id.toLong(),
            uri = android.net.Uri.parse(s.url),
            title = s.title,
            artist = s.singer,
            album = s.album,
            durationMs = s.durationMs.toLong(),
            artUri = android.net.Uri.parse(s.coverUri),
        )
    } else com.music.spotui.extensions.ExtensionAudio.localTrack(s)

private val Page = Color(0xFF121212)
private val Card = Color(0xFF1E1E1E)
private val CanvasFill = Color(0xFF151515)
private val Muted = Color(0xFFA9A9A9)
private val Orange = Color(0xFFC9773A)
private val Blue = Color(0xFF2F5FD0)
private val Cream = Color(0xFFEFE0C4)
private val GridLine = Color(0xFF262626)
private val Selection = Color(0xFF35DFC6)
private val PlayheadGreen = Color(0xFF3BE477)
private val KeyPink = Color(0xFFD8448C)
private val VocalBlue = Color(0xFF7FA8FF)
private val VocalBlueSoft = Color(0xFFB9CDFF)
private val SaveGreen = Color(0xFF1ED760)

/**
 * The transition editor: the two songs of one junction of a playlist, their waveforms, the window
 * the mix runs for, where each song's part begins and ends, and the preset that plays it. It
 * writes one [MixEdit] under the list it was opened from, which the planner reads before it
 * decides (see [com.music.spotui.automix.AutoMix.decide]).
 *
 * The page is laid out the way the official one is: the outgoing song, the window between it and
 * the next one, the next song, then the presets along the bottom. Every block has its own room —
 * nothing is drawn over anything else — except the two things the official page floats as well:
 * the play pill and the length chip, inside the window.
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
    // A drag sends its position every frame: the whole drag is one step to undo, not a hundred,
    // and the list is not rewritten a hundred times while the finger is down.
    val lastChangeAt = remember { longArrayOf(0L) }
    fun change(next: MixEdit) {
        if (next == edit) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastChangeAt[0] > 600L) history.add(edit)
        lastChangeAt[0] = now
        edit = next
    }

    var scrub by remember { mutableStateOf(0f) }
    var previewing by remember { mutableStateOf(false) }
    /**
     * Where the window itself begins in the first song (seconds). The preview starts a lead before
     * it — the deck needs time to prepare — but the playhead's zero is *here*: the canvas draws the
     * window and nothing else, so the hand that walks it must start where the window starts, or
     * everything heard reads as late by the lead (which is what it did).
     */
    var previewAt by remember { mutableStateOf(0.0) }

    /**
     * Where the preview's song was actually told to start (seconds of the first song). The player's
     * own clock is read as an offset from its first reading, so this is what that zero means.
     */
    var previewPlaysFrom by remember { mutableStateOf(0.0) }

    val analysisA by rememberAnalysis(a.url)
    val analysisB by rememberAnalysis(b?.url)
    val bpmA = analysisA?.bpm?.roundToInt()?.takeIf { it in 40..220 }
    val bpmB = analysisB?.bpm?.roundToInt()?.takeIf { it in 40..220 }
    val keyA = analysisA?.key?.takeIf { it >= 0 }?.let { app.myspoti.automix.MixPlanner.camelot(it) }
    val keyB = analysisB?.key?.takeIf { it >= 0 }?.let { app.myspoti.automix.MixPlanner.camelot(it) }

    // The window the two songs share, as AutoMix reads the page's bars and the first song's tempo.
    // The same window the engine reads (MixWindow.windowSec): the drawing's shares and the sound
    // are one number, not two that nearly agree.
    val windowSec = app.myspoti.automix.MixWindow.windowSec(edit.bars, bpmA?.toDouble())
    // A few seconds of the first song first, so the player can prepare the second one for the mix.
    // Ten, not six: the deck is armed in the last three seconds before the cue, and only once both
    // songs are placed and buffered. A lead too short left the pair on the faders — no repeat, no
    // voices' cut: both play in the audio chain, and a fader has nothing to play them on.
    val previewLead = 10.0

    // What the engine makes of the pair as it is drawn. A drawing plays in the audio chain only when
    // the plan engine writes a data plan for the pair; refused, the same lines fall back on the
    // player's own faders, where a repeat and a voices' cut have nothing to play on and go silently.
    // This line says which of the two it is, so the page never leaves that to be guessed.
    val engineNote by produceState<EngineNote?>(initialValue = null, edit, analysisA, analysisB) {
        val ra = analysisA
        val rb = analysisB
        if (ra == null || rb == null) { value = null; return@produceState }
        delay(250)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                if (!com.music.spotui.automix.AutoMix.on) EngineNote(EngineNote.Kind.WAIT)
                else if (com.music.spotui.automix.AutoMix.whyNot() != null) EngineNote(EngineNote.Kind.WAIT)
                else if (!com.music.spotui.automix.AutoMix.segueActive) EngineNote(EngineNote.Kind.OFF)
                else {
                    val durA = a.durationMs / 1000.0
                    val earliest = (durA * edit.aOut - windowSec).coerceAtLeast(0.0)
                    val d = com.music.spotui.automix.AutoMix.decide(ra, rb, earliest, sameAlbum = false, listener = 1f, edit = edit)
                    // Not the decision's plan, but the plan the player will actually play: the
                    // editor's own window moves it (and a window that cannot fit the songs drops the
                    // deck for the faders, which carry no repeat and no voices' cut).
                    val mix = app.myspoti.automix.segue.SeguePolicy.timing(d)
                    val played = if (mix != null && edit.windowSet) app.myspoti.automix.MixWindow.apply(
                        mix, edit.aIn, edit.aOut, edit.bIn, edit.bOut,
                        durationA = ra.duration, durationB = rb.duration, entryFloor = rb.contentStart,
                        lines = app.myspoti.automix.MixCurve.Lines(edit.musicA, edit.musicB, edit.vocalA, edit.vocalB),
                        maxLength = windowSec,
                    ) else mix
                    val plan = played?.segue
                    val bad = plan?.let { app.myspoti.automix.segue.SegueValidator.structural(it) } ?: emptyList()
                    when {
                        mix == null -> EngineNote(EngineNote.Kind.FADERS, why = d.why.take(60))
                        plan == null -> EngineNote(EngineNote.Kind.FADERS, why = "the window does not fit")
                        bad.isNotEmpty() -> EngineNote(EngineNote.Kind.INVALID, why = bad.joinToString(", ") { it.name })
                        else -> EngineNote(
                            EngineNote.Kind.DECK,
                            sec = (played?.length ?: plan.span.lengthUs / 1_000_000.0),
                            loops = plan.gestures.size,
                            cuts = plan.lanes.count { it.target == app.myspoti.automix.segue.Target.VOCAL_SPLIT },
                        )
                    }
                }
            }.getOrElse { EngineNote(EngineNote.Kind.INVALID, why = it.message?.take(60) ?: "error") }
        }
    }

    /**
     * The preview is the pair played here, for real: the edit is heard (the planner reads it, the
     * entry on disk stays as it was), the player starts a little before the window, and the mix that
     * comes is the one the settings describe — the engine's own, not a drawing of it.
     */
    fun startPreview() {
        val next = b
        if (next == null) {
            Toast.makeText(context, context.getString(R.string.transition_preview_no_next), Toast.LENGTH_SHORT).show()
            return
        }
        // The app can only play and mix audio it has: a file of the phone, a download, an extension.
        fun reachable(s: SongsModel) = s.url.startsWith("file:") || s.url.startsWith("content:") ||
            com.music.spotui.data.offline.OfflineStore.isDownloaded(s.spotifyTrackId) ||
            com.music.spotui.extensions.Extensions.hasAudioSource()
        if (!reachable(a) || !reachable(next)) {
            Toast.makeText(context, context.getString(R.string.transition_preview_no_audio), Toast.LENGTH_LONG).show()
            return
        }
        // Before it is heard, which way it will be heard: a pair the engine has no data plan for
        // plays its lines on the faders, and a repeat or a voices' cut is lost there — said now
        // rather than left to be wondered at.
        val flat = engineNote?.kind
        if (flat == EngineNote.Kind.FADERS || flat == EngineNote.Kind.INVALID) {
            Toast.makeText(context, context.getString(R.string.transition_preview_flat), Toast.LENGTH_LONG).show()
        }
        MixEdits.hear(contextUri, a.url, edit)
        runCatching { com.music.spotui.di.LocalPlayer.autoMixSettingsChanged() }
        val durA = a.durationMs / 1000.0
        val from = (durA * edit.aOut - windowSec - previewLead)
            .coerceAtLeast(durA * edit.aIn).coerceAtLeast(0.0)
        previewPlaysFrom = from
        val pair = runCatching { listOf(trackOf(a), trackOf(next)) }.getOrNull()
        if (pair == null) {
            Toast.makeText(context, context.getString(R.string.transition_preview_no_audio), Toast.LENGTH_LONG).show()
            return
        }
        com.music.spotui.di.LocalPlayer.play(
            pair, 0,
            context = a.title,
            contextUri = contextUri,
            startMs = (from * 1000).toLong(),
        )
        // The same window the plan line and the drawing use: ending at the listener's cut, one
        // page's length long — and never before the part's own start.
        previewAt = (durA * edit.aOut - windowSec).coerceAtLeast(durA * edit.aIn).coerceAtLeast(0.0)
        previewing = true
    }

    /** The preview is over: back to whatever was playing, and the disk's own entry again. */
    fun stopPreview() {
        runCatching { com.music.spotui.di.LocalPlayer.stop() }
        MixEdits.hear(contextUri, a.url, null)
        runCatching { com.music.spotui.di.LocalPlayer.autoMixSettingsChanged() }
        previewing = false
        // What the sound did while the preview played, said out loud: the engine's own numbers for
        // the mix — whether the deck was armed, how far its two chains are from their players, how
        // many repeat passes were replayed and how deep the voices' cut went. A popup on the page
        // is read and quoted; a grey line at the foot of a long page is not.
        val lines = com.music.spotui.automix.AutoMix.journalSnapshot
        val said = lines.lastOrNull { it.startsWith("chain:") }
            ?: lines.lastOrNull { it.startsWith("segue") || it.contains("fade") || it.contains("deck") }
            ?: lines.lastOrNull()
        if (said != null) {
            Toast.makeText(context, said.take(240), Toast.LENGTH_LONG).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (previewing) runCatching { com.music.spotui.di.LocalPlayer.stop() }
            MixEdits.hear(contextUri, a.url, null)
        }
    }

    // The playhead is the player's own position read against the window's own start, not against
    // the moment the preview was asked for: the preview opens a lead before the window (the deck
    // has to be prepared), and a zero at the tap put the hand that far ahead of the sound, so every
    // line looked like it was heard late. During the lead the hand waits at the window's edge.
    LaunchedEffect(previewing) {
        if (!previewing) {
            scrub = 0f
            return@LaunchedEffect
        }
        // The player's position is not a place in the song, it is a clock that starts at zero
        // wherever the item was told to begin — and a mix's two players do not even agree on that
        // (one counts from the item's start, the other from the place it was cued at). Read as an
        // absolute place it therefore sat below the window's start and the hand never left the
        // edge; read as an offset from the first reading, either zero lands where the song really
        // started.
        var base = Double.NaN
        var lastPos = Double.NaN
        var still = 0
        while (previewing) {
            val pos = runCatching { com.music.spotui.di.LocalPlayer.position() / 1000.0 }.getOrDefault(0.0)
            if (base.isNaN()) base = pos
            // Past the cut the queue moves to the second song and its clock restarts from its own
            // beginning: the hand holds at the cut instead of jumping back to the window's edge.
            val place = if (lastPos.isFinite() && pos < lastPos - 1.0) previewAt + windowSec
            else previewPlaysFrom + (pos - base)
            scrub = ((place - previewAt) / windowSec).coerceIn(0.0, 1.0).toFloat()
            // A little past the window: a mix that lands on the next downbeat must not be cut.
            if (place > previewAt + windowSec + (if (com.music.spotui.automix.AutoMix.on) 12.0 else 3.0)) break
            if (!com.music.spotui.di.LocalPlayer.active.value) break
            // Paused (or the player gone): the playhead stands still, and so does this loop.
            still = if (pos == lastPos) still + 1 else 0
            lastPos = pos
            if (still > 150) break
            delay(33)
        }
        scrub = 0f
        if (previewing) stopPreview()
    }

    Column(Modifier.fillMaxSize().background(Page).systemBarsPadding().navigationBarsPadding()) {
        TopBar(
            canUndo = history.isNotEmpty(),
            onClose = { navController.popBackStack() },
            onUndo = { if (history.isNotEmpty()) edit = history.removeAt(history.lastIndex) },
            onSave = {
                MixEdits.set(contextUri, a.url, edit)
                Toast.makeText(context, context.getString(R.string.transition_saved), Toast.LENGTH_SHORT).show()
                com.music.spotui.automix.AutoMix.journal(
                    "transition ${a.title} → ${b?.title ?: "next"}: ${edit.preset.wire} ${edit.bars} bars" +
                        (if (edit.windowSet) " a ${pct(edit.aIn)}-${pct(edit.aOut)} b ${pct(edit.bIn)}-${pct(edit.bOut)}" else "")
                )
                // The pair may be the one being prepared right now: its plan is asked for again.
                runCatching { com.music.spotui.di.LocalPlayer.autoMixSettingsChanged() }
                navController.popBackStack()
            },
        )

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // The one switch the whole page depends on: with AutoMix off nothing is mixed at all,
            // and it lives in the settings. Here it is, one tap away.
            if (!com.music.spotui.automix.AutoMix.on) {
                AutoMixOffCard {
                    com.music.spotui.automix.AutoMix.set(true)
                    runCatching { com.music.spotui.di.LocalPlayer.autoMixSettingsChanged() }
                }
            }
            SongSection(
                song = a,
                bpm = bpmA,
                key = keyA,
                startFrac = edit.aIn,
                endFrac = edit.aOut,
                onRange = { s, e -> change(edit.copy(aIn = s, aOut = e)) },
            )
            Spacer(Modifier.height(2.dp))
            WaveWindow(
                edit = edit,
                scrub = scrub,
                previewing = previewing,
                analysisA = analysisA,
                analysisB = analysisB,
                seed = a.url,
                onScrub = { scrub = it },
                onTogglePreview = { if (previewing) stopPreview() else startPreview() },
                onPickBars = { change(edit.copy(bars = it)) },
                onChange = { change(it) },
                pillText = if (previewing) stringResource(R.string.transition_preview_stop)
                else stringResource(R.string.transition_preview),
            )
            // The chip straddles the panel's foot, so the room for it comes before anything else.
            Spacer(Modifier.height(22.dp))
            if (edit.preset == MixEdit.Preset.CUSTOM) {
                LoopRow(
                    label = stringResource(R.string.transition_song_one),
                    dot = Orange,
                    spec = edit.loopA,
                    onChange = { change(edit.copy(loopA = it)) },
                )
                LoopRow(
                    label = stringResource(R.string.transition_song_two),
                    dot = Blue,
                    spec = edit.loopB,
                    onChange = { change(edit.copy(loopB = it)) },
                )
                CurveLegend(edit)
            }
            if (b != null) {
                SongSection(
                    song = b,
                    bpm = bpmB,
                    key = keyB,
                    startFrac = edit.bIn,
                    endFrac = edit.bOut,
                    onRange = { s, e -> change(edit.copy(bIn = s, bOut = e)) },
                )
            } else {
                UnknownNextRow()
            }
            MixStatusLine(edit = edit, bpmA = bpmA, a = a, b = b)
            EngineLine(engineNote)
            EngineJournal()
            Spacer(Modifier.height(10.dp))
            PresetsTitle()
            Spacer(Modifier.height(14.dp))
        }

        // The presets sit on their own bar at the page's foot: opaque, with a rule above it, so the
        // songs scrolling under it never show through.
        Column(Modifier.fillMaxWidth().background(Page)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF232323)))
            PresetBar(current = edit.preset, onPick = { preset -> change(edit.copy(preset = preset)) })
        }
    }
}

/** Close · the page's name · undo · save. */
@Composable
private fun TopBar(canUndo: Boolean, onClose: () -> Unit, onUndo: () -> Unit, onSave: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp),
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Card).clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(R.string.transition_close),
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.transition_beta),
            color = Color(0xFFE8E8E8),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Card)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Card)
                .clickable(enabled = canUndo) { onUndo() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.SettingsBackupRestore,
                contentDescription = stringResource(R.string.transition_undo),
                tint = if (canUndo) Color.White else Color(0xFF5E5E5E),
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(color = SaveGreen, shape = RoundedCornerShape(50), modifier = Modifier.clickable { onSave() }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    stringResource(R.string.transition_save),
                    color = Color.Black,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * A song of the junction — cover, name, artist, tempo, key and length, as the official page lists
 * it — and, under it, the part of the song this transition uses: two grips on a track, with the
 * two times they stand for. The listener's own start and end, kept in the edit.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SongSection(
    song: SongsModel,
    bpm: Int?,
    key: Pair<Int, Boolean>?,
    startFrac: Float,
    endFrac: Float,
    onRange: (Float, Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlideImage(
                model = song.coverUri,
                contentDescription = "",
                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(6.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    song.singer.ifBlank { song.album },
                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (bpm != null) Text(stringResource(R.string.transition_bpm, bpm), color = Muted, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (key != null) {
                        KeyBadge(key)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(durationLabel(song.durationMs), color = Muted, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        SongRange(song.durationMs, startFrac, endFrac, onRange)
    }
}

/** The two grips of one song's part, with what each stands for. */
@Composable
private fun SongRange(durationMs: Int, startFrac: Float, endFrac: Float, onRange: (Float, Float) -> Unit) {
    val whole = startFrac < 0.004f && endFrac > 0.996f
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.transition_part), color = Muted, fontSize = 11.sp)
            Spacer(Modifier.width(8.dp))
            // Two labelled times rather than one run: a right-to-left page would read a single
            // "start — end" line back to front.
            Text(
                stringResource(R.string.transition_from) + " " + timeLabel(durationMs, startFrac),
                color = Color(0xFFD7D7D7), fontSize = 11.sp, fontWeight = FontWeight.Medium,
            )
            Text("  ·  ", color = Muted, fontSize = 11.sp)
            Text(
                stringResource(R.string.transition_to) + " " + timeLabel(durationMs, endFrac),
                color = Color(0xFFD7D7D7), fontSize = 11.sp, fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            if (!whole) Text(
                stringResource(R.string.transition_part_whole),
                color = Color(0xFF8CB6FF), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onRange(0f, 1f) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        RangeTrack(startFrac, endFrac, onRange)
    }
}

/**
 * The track under a song: the whole length as a line, the part the transition uses as a brighter
 * run between two round grips. Dragging a grip moves the song's start (or end); the two never
 * cross, and there is always at least [MIN_PART] of the song between them. The grips are kept
 * inside the track's ends, clear of the page's edge.
 */
@Composable
private fun RangeTrack(startFrac: Float, endFrac: Float, onRange: (Float, Float) -> Unit) {
    val start = rememberUpdatedState(startFrac)
    val end = rememberUpdatedState(endFrac)
    val change = rememberUpdatedState(onRange)
    Box(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                var grip = 0
                val pad = GRIP_PAD.toPx()
                val span = (size.width - 2f * pad).coerceAtLeast(1f)
                fun gripX(f: Float) = pad + span * f
                fun moved(x: Float) {
                    val f = ((x - pad) / span).coerceIn(0f, 1f)
                    if (grip == 1) change.value(f.coerceAtMost(end.value - MIN_PART).coerceAtLeast(0f), end.value)
                    else change.value(start.value, f.coerceAtLeast(start.value + MIN_PART).coerceAtMost(1f))
                }
                detectDragGestures(
                    onDragStart = { at ->
                        // The nearer grip is the one taken; it follows the finger from the first move on.
                        grip = if (abs(at.x - gripX(start.value)) <= abs(at.x - gripX(end.value))) 1 else 2
                    },
                    onDrag = { pointer, _ -> moved(pointer.position.x) },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val pad = GRIP_PAD.toPx()
            val span = (w - 2f * pad).coerceAtLeast(1f)
            val bar = 6.dp.toPx()
            fun x(f: Float) = pad + span * f
            drawRoundRect(
                color = Color(0xFF2E2E2E),
                topLeft = Offset(pad, cy - bar / 2f),
                size = Size(span, bar),
                cornerRadius = CornerRadius(bar / 2f),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.45f),
                topLeft = Offset(x(startFrac), cy - bar / 2f),
                size = Size((span * (endFrac - startFrac)).coerceAtLeast(bar), bar),
                cornerRadius = CornerRadius(bar / 2f),
            )
            listOf(startFrac, endFrac).forEach { f ->
                drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(x(f), cy))
                drawCircle(Page, radius = 3.dp.toPx(), center = Offset(x(f), cy))
            }
        }
    }
}

/** The junction's second half when the list ends here (or the page was opened without one). */
@Composable
private fun UnknownNextRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Box(
            Modifier.size(54.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232323)),
            contentAlignment = Alignment.Center,
        ) { Text("?", color = Color(0xFF6E6E6E), fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.transition_next_song), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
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

/** The window's height: two panels, one for each song, and the gap between them. */
private val WAVE_HEIGHT = 300.dp

/**
 * One song's own half of the window, in the canvas' pixels: its music from the top down to the
 * floor, and under the floor the strip its voices are cut in. The two songs share no pixel, so
 * their lines never fight for the same grip.
 */
private class PanelGeom(val top: Float, val bottom: Float) {
    /** The floor of the music: the voices' strip lies under it. */
    val floor: Float get() = top + (bottom - top) * 0.64f

    /** How deep a voices line may cut. */
    val depth: Float get() = (bottom - floor).coerceAtLeast(1f)

    /** A music level (1 whole, 0 silent) in pixels, from the panel's top down to its floor. */
    fun y(level: Float): Float = floor + (top - floor) * level.coerceIn(0f, 1f)

    /** A voices cut (0 flat, 1 deepest) in pixels, from the floor down. */
    fun voiceY(cut: Float): Float = floor + depth * cut.coerceIn(0f, 1f)

    /** The finger's height, read back as a music level. */
    fun levelAt(y: Float): Float = ((floor - y) / (floor - top).coerceAtLeast(1f)).coerceIn(0f, 1f)

    /** The finger's height, read back as a voices cut. */
    fun depthAt(y: Float): Float = ((y - floor) / depth).coerceIn(0f, 1f)
}

/** One line's three grips, in the canvas' pixels: its start, its middle (its shape), its end. */
private class LineGeom(val start: Offset, val mid: Offset, val end: Offset)

/** Where the two panels and their four lines sit: the same numbers draw them and catch them. */
private class WaveGeom(
    val l: Float,
    val r: Float,
    val a: PanelGeom,
    val b: PanelGeom,
    val musicA: LineGeom,
    val musicB: LineGeom,
    val vocalA: LineGeom,
    val vocalB: LineGeom,
)

/** The closest a line's two ends may come: a line shorter than this would be a step. */
private const val MIN_SPAN = 0.06f

/** Slots per line in the window's grips: its start, its middle, its end, then its points. */
private const val GRIPS = 8

/** Points a line may hold: enough to draw a shape, few enough to still catch one with a thumb. */
private const val MAX_POINTS = 4

/** The repeats' ends, named outside the grips' own numbering: the first song's A and B, the second's. */
private const val LOOP_1A = 100
private const val LOOP_1B = 101
private const val LOOP_2A = 102
private const val LOOP_2B = 103

/** The edit with one of those four lines replaced. */
private fun withLine(e: MixEdit, index: Int, line: app.myspoti.automix.MixCurve.Line): MixEdit = when (index) {
    0 -> e.copy(musicA = line)
    1 -> e.copy(musicB = line)
    2 -> e.copy(vocalA = line)
    else -> e.copy(vocalB = line)
}

/** A line with its [index]th point moved to [at] of the window and [value] of its own scale. */
private fun withPoint(
    line: app.myspoti.automix.MixCurve.Line,
    index: Int,
    at: Float,
    value: Float,
): app.myspoti.automix.MixCurve.Line {
    if (index !in line.points.indices) return line
    val points = line.points.toMutableList()
    points[index] = app.myspoti.automix.MixCurve.Point(
        x = at.coerceIn(line.start + 0.005f, line.end - 0.005f),
        y = value.coerceIn(0f, 1f),
    )
    return line.copy(points = points)
}

/** One of the four lines with the panel it lives in and the grips it has there. */
private class LineRef(
    val line: app.myspoti.automix.MixCurve.Line,
    val voices: Boolean,
    val panel: PanelGeom,
    val geom: LineGeom,
)

/** The four lines with their panels: the first song's music and voices above, the second's below. */
private fun refsOf(e: MixEdit, g: WaveGeom): List<LineRef> = listOf(
    LineRef(e.musicA, false, g.a, g.musicA),
    LineRef(e.musicB, false, g.b, g.musicB),
    LineRef(e.vocalA, true, g.a, g.vocalA),
    LineRef(e.vocalB, true, g.b, g.vocalB),
)

/** Where a point of a line sits, in the canvas' pixels: a level up its panel, or a cut down it. */
private fun pointPx(g: WaveGeom, ref: LineRef, p: app.myspoti.automix.MixCurve.Point): Offset {
    val x = shareX(g, p.x)
    val y = if (ref.voices) ref.panel.voiceY(p.y) else ref.panel.y(p.y)
    return Offset(x, y)
}

/** A share of the window, along the canvas. */
private fun shareX(g: WaveGeom, t: Float): Float = g.l + (g.r - g.l) * t.coerceIn(0f, 1f)

/** The grip nearest the finger: a line's end, its middle, one of its points, or a repeat's ends. */
private fun nearestGrip(x: Float, y: Float, g: WaveGeom, e: MixEdit, near: Float): Int {
    var best = 0
    var bestD = near
    refsOf(e, g).forEachIndexed { i, ref ->
        val grips = buildList {
            add(0 to ref.geom.start)
            // A line with points has no middle grip: the points are its shape now.
            if (ref.line.points.isEmpty()) add(1 to ref.geom.mid)
            add(2 to ref.geom.end)
            ref.line.points.forEachIndexed { k, p -> if (k < MAX_POINTS) add(3 + k to pointPx(g, ref, p)) }
        }
        for ((slot, p) in grips) {
            val d = dist(x, y, p.x, p.y)
            if (d <= bestD) { bestD = d; best = i * GRIPS + slot + 1 }
        }
    }
    // Each repeat's two ends sit on its own panel's top edge, where nothing else is gripped.
    fun reach(px: Float, py: Float, code: Int) {
        val d = dist(x, y, px, py)
        if (d <= bestD) { bestD = d; best = code }
    }
    if (e.loopA.on) {
        reach(shareX(g, e.loopA.start), g.a.top, LOOP_1A)
        reach(shareX(g, e.loopA.end), g.a.top, LOOP_1B)
    }
    if (e.loopB.on) {
        reach(shareX(g, e.loopB.start), g.b.top, LOOP_2A)
        reach(shareX(g, e.loopB.end), g.b.top, LOOP_2B)
    }
    return best
}

/** A long press on a line puts a point on it, at the height of the finger — on that song's panel. */
private fun addPointAt(
    p: Offset,
    g: WaveGeom,
    e: MixEdit,
    left: Float,
    right: Float,
    width: Float,
    near: Float,
    onChange: (MixEdit) -> Unit,
) {
    val span = (right - left).coerceAtLeast(0.01f)
    val at = ((p.x / width.coerceAtLeast(1f) - left) / span).coerceIn(0f, 1f)
    var bestIndex = -1
    var bestD = near
    refsOf(e, g).forEachIndexed { i, ref ->
        if (at <= ref.line.start + 0.02f || at >= ref.line.end - 0.02f) return@forEachIndexed
        val d = if (ref.voices) {
            kotlin.math.abs(p.y - ref.panel.voiceY(app.myspoti.automix.MixCurve.voiceDepth(at.toDouble(), ref.line).toFloat()))
        } else {
            kotlin.math.abs(p.y - ref.panel.y(app.myspoti.automix.MixCurve.level(at.toDouble(), ref.line, outgoing = i == 0).toFloat()))
        }
        if (d < bestD) { bestD = d; bestIndex = i }
    }
    if (bestIndex < 0) return
    val ref = refsOf(e, g)[bestIndex]
    if (ref.line.points.size >= MAX_POINTS) return
    val value = if (ref.voices) ref.panel.depthAt(p.y) else ref.panel.levelAt(p.y)
    val x = at.coerceIn(ref.line.start + 0.01f, ref.line.end - 0.01f)
    val point = app.myspoti.automix.MixCurve.Point(x, value)
    onChange(withLine(e, bestIndex, ref.line.copy(points = ref.line.points + point)))
}

/** Two taps on a point take it off its line. */
private fun removePointAt(p: Offset, g: WaveGeom, e: MixEdit, near: Float, onChange: (MixEdit) -> Unit) {
    var bestIndex = -1
    var bestK = -1
    var bestD = near
    refsOf(e, g).forEachIndexed { i, ref ->
        ref.line.points.forEachIndexed { k, pt ->
            val q = pointPx(g, ref, pt)
            val d = dist(p.x, p.y, q.x, q.y)
            if (d <= bestD) { bestD = d; bestIndex = i; bestK = k }
        }
    }
    if (bestIndex < 0) return
    val line = refsOf(e, g)[bestIndex].line
    onChange(withLine(e, bestIndex, line.copy(points = line.points.filterIndexed { k, _ -> k != bestK })))
}

/**
 * The window between the two songs, drawn as one panel per song: the first song's above — its waves
 * rising from its floor, its music line from the top down, its voices' strip under the floor — and
 * the second's below with the same three of its own. Nothing is shared between the panels: not a
 * line, not a grip, not a repeat, so a thumb on one song can never move the other.
 *
 * Custom hands the listener those lines: ends dragged along the window, a middle dragged for the
 * bend (the music) or the cut (the voices), a long press for a point of their own. Each song's
 * repeat is drawn on its own panel's top edge, with A and B at the two ends of the stretch.
 */
@Composable
private fun WaveWindow(
    edit: MixEdit,
    scrub: Float,
    previewing: Boolean,
    analysisA: app.myspoti.automix.TrackAnalysis?,
    analysisB: app.myspoti.automix.TrackAnalysis?,
    seed: String,
    onScrub: (Float) -> Unit,
    onTogglePreview: () -> Unit,
    onPickBars: (Int) -> Unit,
    /** Everything the window itself changes: a line's ends or shape, a point on it, a repeat. */
    onChange: (MixEdit) -> Unit,
    pillText: String,
) {
    val half = (0.10f + 0.34f * (edit.bars / 16f)).coerceIn(0.12f, 0.44f)
    val left = 0.5f - half
    val right = 0.5f + half
    val editable = edit.preset == MixEdit.Preset.CUSTOM
    // Named apart: inside the canvas `density` is the drawing's own, a Float.
    val localDensity = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraintsCompat(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = with(localDensity) { WAVE_HEIGHT.toPx() }
        fun dp(v: Float) = with(localDensity) { v.dp.toPx() }
        // The finger owns the line. What the drag has drawn so far is kept here and drawn at once,
        // without waiting for the page above to recompose and hand the edit back down; a drag that
        // had to wait for that round trip is the lag that was felt. The same value is handed to the
        // page on every frame (the plan, the read-out and the entry on disk all follow it), and the
        // hand-back is dropped when the finger lifts, where the two agree.
        var dragEdit by remember { mutableStateOf<MixEdit?>(null) }
        val shown = dragEdit ?: edit
        val geom = waveGeometry(wPx, hPx, { v -> dp(v) }, left, right, shown)
        val live = rememberUpdatedState(geom)
        val liveEdit = rememberUpdatedState(shown)
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(WAVE_HEIGHT)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CanvasFill)
                    // A grip under the finger moves that song's line (or one of its points);
                    // anywhere else scrubs the window.
                    .pointerInput(left, right, editable) {
                        var grab = 0
                        detectDragGestures(
                            onDragStart = { at ->
                                grab = if (!editable) 0 else nearestGrip(at.x, at.y, live.value, liveEdit.value, dp(30f))
                            },
                            onDragEnd = { dragEdit = null },
                            onDragCancel = { dragEdit = null },
                            onDrag = { change, _ ->
                                val g = live.value
                                val e = liveEdit.value
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val span = (right - left).coerceAtLeast(0.01f)
                                val at = ((change.position.x / w - left) / span).coerceIn(0f, 1f)
                                val nextEdit: MixEdit? = when {
                                    // Each repeat's two ends, kept apart by a stretch that can be heard.
                                    grab == LOOP_1A ->
                                        e.copy(loopA = e.loopA.copy(from = at.coerceAtMost(e.loopA.to - MIN_SPAN).coerceAtLeast(0f)))
                                    grab == LOOP_1B ->
                                        e.copy(loopA = e.loopA.copy(to = at.coerceAtLeast(e.loopA.from + MIN_SPAN).coerceAtMost(1f)))
                                    grab == LOOP_2A ->
                                        e.copy(loopB = e.loopB.copy(from = at.coerceAtMost(e.loopB.to - MIN_SPAN).coerceAtLeast(0f)))
                                    grab == LOOP_2B ->
                                        e.copy(loopB = e.loopB.copy(to = at.coerceAtLeast(e.loopB.from + MIN_SPAN).coerceAtMost(1f)))
                                    grab > 0 -> {
                                        val index = (grab - 1) / GRIPS
                                        val slot = (grab - 1) % GRIPS
                                        val ref = refsOf(e, g)[index]
                                        // The finger read in that line's own panel, and its own kind.
                                        val level = ref.panel.levelAt(change.position.y)
                                        val cut = ref.panel.depthAt(change.position.y)
                                        val next = when {
                                            slot == 0 -> ref.line.copy(from = at.coerceAtMost(ref.line.end - MIN_SPAN).coerceAtLeast(0f))
                                            slot == 1 -> ref.line.copy(shape = if (ref.voices) cut else shapeAt(level, 0.5f, outgoing = index == 0))
                                            slot == 2 -> ref.line.copy(to = at.coerceAtLeast(ref.line.start + MIN_SPAN).coerceAtMost(1f))
                                            else -> withPoint(ref.line, slot - 3, at, if (ref.voices) cut else level)
                                        }
                                        withLine(e, index, next)
                                    }
                                    else -> null
                                }
                                // Drawn now, handed over now: the scrub is the only thing a drag away
                                // from a grip does, and it is the playhead's, not the plan's.
                                if (nextEdit != null) {
                                    dragEdit = nextEdit
                                    onChange(nextEdit)
                                } else onScrub(at)
                            },
                        )
                    }
                    // Long press on a line adds a point of the listener's; two taps take one away.
                    .pointerInput(left, right, editable) {
                        detectTapGestures(
                            onTap = { p ->
                                val f = (p.x / size.width.toFloat().coerceAtLeast(1f) - left) / (right - left).coerceAtLeast(0.01f)
                                onScrub(f.coerceIn(0f, 1f))
                            },
                            onLongPress = { p ->
                                if (editable) addPointAt(p, live.value, liveEdit.value, left, right, size.width.toFloat(), dp(46f), onChange)
                            },
                            onDoubleTap = { p ->
                                if (editable) removePointAt(p, live.value, liveEdit.value, dp(34f), onChange)
                            },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width

                    fun xOf(t: Float) = shareX(geom, t)

                    // The grid runs through both panels, so the two songs are read against one beat.
                    var gx = 0f
                    while (gx <= w) {
                        drawLine(GridLine, Offset(gx, geom.a.top), Offset(gx, geom.b.bottom), strokeWidth = 1f)
                        gx += (w / 32f).coerceAtLeast(1f)
                    }

                    val barsA = barsOf(analysisA?.barDb, seed, tail = true)
                    val barsB = barsOf(analysisB?.barDb, seed + "b")
                    val centreA = barsOf(analysisA?.barCentre, seed + "c", tail = true)
                    val centreB = barsOf(analysisB?.barCentre, seed + "bc")

                    // A song's own waves, rising from its floor.
                    fun waves(values: FloatArray, panel: PanelGeom, color: Color) {
                        val step = w / values.size
                        values.forEachIndexed { i, db ->
                            val amp = (panel.floor - panel.top) * ((db + 50f) / 44f).coerceIn(0.04f, 1f)
                            val bw = (step * 0.62f).coerceAtLeast(1.3f)
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(i * step + (step - bw) / 2f, panel.floor - amp),
                                size = Size(bw, amp),
                                cornerRadius = CornerRadius(1.2f * density),
                            )
                        }
                    }

                    // The middle band of that song, inside its voices' strip: what a cut takes from.
                    fun centre(values: FloatArray, panel: PanelGeom) {
                        val step = w / values.size
                        values.forEachIndexed { i, db ->
                            val amp = panel.depth * ((db + 50f) / 44f).coerceIn(0.05f, 1f)
                            val bw = (step * 0.58f).coerceAtLeast(1.2f)
                            drawRoundRect(
                                color = Cream.copy(alpha = 0.10f),
                                topLeft = Offset(i * step + (step - bw) / 2f, panel.floor),
                                size = Size(bw, amp),
                                cornerRadius = CornerRadius(1f * density),
                            )
                        }
                    }
                    centre(centreA, geom.a)
                    centre(centreB, geom.b)
                    waves(barsA, geom.a, Orange.copy(alpha = 0.85f))
                    waves(barsB, geom.b, Blue.copy(alpha = 0.85f))

                    // The panel itself: the song's own edge colour, its voices' strip, its window box.
                    fun panelOf(panel: PanelGeom, tint: Color) {
                        drawRoundRect(
                            color = tint,
                            topLeft = Offset(0f, panel.top),
                            size = Size(3.dp.toPx(), panel.bottom - panel.top),
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.06f),
                            start = Offset(0f, panel.floor),
                            end = Offset(w, panel.floor),
                            strokeWidth = 1.dp.toPx(),
                        )
                        drawRoundRect(
                            color = Cream.copy(alpha = 0.05f),
                            topLeft = Offset(0f, panel.floor),
                            size = Size(w, panel.bottom - panel.floor),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = Selection.copy(alpha = 0.10f),
                            topLeft = Offset(geom.l, panel.top),
                            size = Size(geom.r - geom.l, panel.bottom - panel.top),
                            cornerRadius = CornerRadius(7.dp.toPx()),
                        )
                        drawRoundRect(
                            color = Selection,
                            topLeft = Offset(geom.l, panel.top),
                            size = Size(geom.r - geom.l, panel.bottom - panel.top),
                            cornerRadius = CornerRadius(7.dp.toPx()),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                    panelOf(geom.a, Orange)
                    panelOf(geom.b, Blue)

                    val refs = refsOf(edit, geom)

                    fun musicPath(ref: LineRef, outgoing: Boolean): Path {
                        val path = Path()
                        for (i in 0..64) {
                            val t = ref.line.start + (ref.line.end - ref.line.start) * (i / 64f)
                            val py = ref.panel.y(app.myspoti.automix.MixCurve.level(t.toDouble(), ref.line, outgoing).toFloat())
                            if (i == 0) path.moveTo(xOf(t), py) else path.lineTo(xOf(t), py)
                        }
                        return path
                    }
                    fun voicePath(ref: LineRef): Path {
                        val path = Path()
                        for (i in 0..48) {
                            val t = ref.line.start + (ref.line.end - ref.line.start) * (i / 48f)
                            val py = ref.panel.voiceY(app.myspoti.automix.MixCurve.voiceDepth(t.toDouble(), ref.line).toFloat())
                            if (i == 0) path.moveTo(xOf(t), py) else path.lineTo(xOf(t), py)
                        }
                        return path
                    }
                    // Where a line is flat: before it starts and after it ends, on its own panel.
                    fun flat(ref: LineRef, t0: Float, t1: Float, value: Float, color: Color) {
                        if (t1 - t0 <= 0.002f) return
                        val y0 = if (ref.voices) ref.panel.voiceY(value) else ref.panel.y(value)
                        drawLine(color, Offset(xOf(t0), y0), Offset(xOf(t1), y0), strokeWidth = 1.4.dp.toPx())
                    }
                    // Song one holds whole before its line starts; song two is silent until it does.
                    flat(refs[0], 0f, refs[0].line.start, 1f, Color.White.copy(alpha = 0.26f))
                    flat(refs[0], refs[0].line.end, 1f, 0f, Color.White.copy(alpha = 0.26f))
                    flat(refs[1], 0f, refs[1].line.start, 0f, Cream.copy(alpha = 0.26f))
                    flat(refs[1], refs[1].line.end, 1f, 1f, Cream.copy(alpha = 0.26f))
                    flat(refs[2], 0f, refs[2].line.start, 0f, VocalBlue.copy(alpha = 0.26f))
                    flat(refs[2], refs[2].line.end, 1f, 0f, VocalBlue.copy(alpha = 0.26f))
                    flat(refs[3], 0f, refs[3].line.start, 0f, VocalBlueSoft.copy(alpha = 0.26f))
                    flat(refs[3], refs[3].line.end, 1f, 0f, VocalBlueSoft.copy(alpha = 0.26f))

                    drawPath(musicPath(refs[0], outgoing = true), Color.White.copy(alpha = 0.92f), style = Stroke(width = 2.0.dp.toPx()))
                    drawPath(musicPath(refs[1], outgoing = false), Cream, style = Stroke(width = 2.0.dp.toPx()))
                    drawPath(voicePath(refs[3]), VocalBlueSoft, style = Stroke(width = 1.9.dp.toPx()))
                    drawPath(voicePath(refs[2]), VocalBlue, style = Stroke(width = 2.0.dp.toPx()))

                    // The playhead, through both panels, with its handle on the first one.
                    val px = xOf(scrub.coerceIn(0f, 1f))
                    drawLine(PlayheadGreen, Offset(px, geom.a.top), Offset(px, geom.b.bottom), strokeWidth = 2.4.dp.toPx())
                    drawCircle(PlayheadGreen, radius = 4.dp.toPx(), center = Offset(px, geom.a.top + 6.dp.toPx()))

                    if (editable) {
                        fun grip(p: Offset, ring: Color, big: Boolean) {
                            val r = if (big) 8.dp.toPx() else 6.dp.toPx()
                            drawCircle(ring, radius = r, center = p)
                            drawCircle(Page, radius = r * 0.45f, center = p)
                        }
                        refs.forEach { ref ->
                            val ring = when {
                                ref.voices -> if (ref.panel === geom.a) VocalBlue else VocalBlueSoft
                                else -> if (ref.panel === geom.a) Color.White else Cream
                            }
                            grip(ref.geom.start, ring.copy(alpha = 0.75f), big = false)
                            // A line with points is the points: its middle grip is gone.
                            if (ref.line.points.isEmpty()) grip(ref.geom.mid, ring, big = true)
                            grip(ref.geom.end, ring.copy(alpha = 0.75f), big = false)
                            ref.line.points.forEach { p -> grip(pointPx(geom, ref, p), ring, big = true) }
                        }
                        // Each repeat, in its own panel: the stretch it holds, and its two ends.
                        fun repeatOn(spec: MixLoop, panel: PanelGeom) {
                            if (!spec.on) return
                            val a0 = xOf(spec.start)
                            val b0 = xOf(spec.end)
                            drawRect(
                                color = PlayheadGreen.copy(alpha = 0.08f),
                                topLeft = Offset(a0, panel.top),
                                size = Size((b0 - a0).coerceAtLeast(1f), panel.bottom - panel.top),
                            )
                            listOf(a0, b0).forEach { x0 ->
                                drawLine(
                                    PlayheadGreen,
                                    Offset(x0, panel.top),
                                    Offset(x0, panel.bottom),
                                    strokeWidth = 1.5.dp.toPx(),
                                )
                                drawCircle(PlayheadGreen, radius = 6.5.dp.toPx(), center = Offset(x0, panel.top))
                                drawCircle(Page, radius = 2.6.dp.toPx(), center = Offset(x0, panel.top))
                            }
                        }
                        repeatOn(edit.loopA, geom.a)
                        repeatOn(edit.loopB, geom.b)
                    }
                }

                // The play pill, floating over the drawing (never over its grips).
                Surface(
                    color = Color(0xFFF4F4F4),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                        .clickable { onTogglePreview() },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Box(
                            Modifier.size(15.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1A1A1A)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (previewing) Box(Modifier.size(6.dp).background(Color.White))
                            else Canvas(Modifier.size(6.dp)) {
                                val p = Path().apply {
                                    moveTo(0f, 0f); lineTo(size.width, size.height / 2f); lineTo(0f, size.height); close()
                                }
                                drawPath(p, Color.White)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(pillText, color = Color(0xFF1A1A1A), fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }

            // The length chip, on the panel's foot: half of it over the bars, half of it below them.
            Box(Modifier.align(Alignment.BottomCenter).offset(y = 16.dp)) {
                BarsChip(bars = edit.bars, onPick = onPickBars)
            }
        }
    }
}

/**
 * One song's repeat, under its panel: on or off, then how many passes the stretch marked on that
 * song's own window makes before the song carries on ([app.myspoti.automix.MixCurve.Loop]).
 */
@Composable
private fun LoopRow(label: String, dot: Color, spec: MixLoop, onChange: (MixLoop) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(dot))
        Spacer(Modifier.width(7.dp))
        Text(label, color = Muted, fontSize = 11.sp, modifier = Modifier.width(12.dp))
        Text(
            text = "↻ " + stringResource(R.string.transition_loop),
            color = if (spec.on) Color(0xFF101010) else Color(0xFFD7D7D7),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (spec.on) PlayheadGreen else Color(0xFF2A2A2A))
                .clickable { onChange(spec.copy(on = !spec.on)) }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        if (spec.on) {
            Spacer(Modifier.width(10.dp))
            MixEdit.LOOPS.forEach { n ->
                Text(
                    text = stringResource(R.string.transition_loop_times, n),
                    color = if (spec.count == n) Color(0xFF101010) else Color(0xFFD7D7D7),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (spec.count == n) PlayheadGreen else Color(0xFF2A2A2A))
                        .clickable { onChange(spec.copy(count = n)) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

/** The four hands, named: a row per kind, and inside it a value per song. */
@Composable
private fun CurveLegend(edit: MixEdit) {
    val one = stringResource(R.string.transition_song_one)
    val two = stringResource(R.string.transition_song_two)
    val flat = stringResource(R.string.transition_vocals_flat)
    fun pctText(v: Float) = (v.coerceIn(0f, 1f) * 100).roundToInt().toString() + "%"
    // A line as the page says it: where it starts and ends, then (for the voices) how far it cuts.
    fun span(l: app.myspoti.automix.MixCurve.Line) = pctText(l.from) + "–" + pctText(l.to)
    fun voices(l: app.myspoti.automix.MixCurve.Line) =
        span(l) + " · " + if (l.shape <= 0.005f) flat else pctText(l.shape)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        LegendRow(Color.White, stringResource(R.string.transition_music), one + " " + span(edit.musicA), two + " " + span(edit.musicB))
        LegendRow(VocalBlue, stringResource(R.string.transition_vocals), one + " " + voices(edit.vocalA), two + " " + voices(edit.vocalB))
        Text(
            stringResource(R.string.transition_curve_hint),
            color = Color(0xFF7A7A7A), fontSize = 10.sp,
            modifier = Modifier.padding(start = 13.dp, top = 2.dp),
        )
    }
}

@Composable
private fun LegendRow(dot: Color, label: String, first: String, second: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
    ) {
        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(dot))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color(0xFFD7D7D7), fontSize = 11.sp, modifier = Modifier.width(56.dp))
        Text(first, color = Muted, fontSize = 11.sp)
        Spacer(Modifier.width(12.dp))
        Text(second, color = Muted, fontSize = 11.sp)
    }
}

/**
 * A song's level at [t] of the window: full until its line starts, its own bend along it, silent
 * once it ends — the same numbers [app.myspoti.automix.MixCurve.shape] writes into the plan.
 */
private fun levelAt(t: Float, line: app.myspoti.automix.MixCurve.Line, outgoing: Boolean): Float =
    app.myspoti.automix.MixCurve.level(t.toDouble(), line, outgoing).toFloat().coerceIn(0f, 1f)

/**
 * The shape a line takes when its middle grip is dragged to [level] at [u] of its span — the
 * inverse of [levelAt], so a grip dragged back where it started writes the number it started with.
 */
private fun shapeAt(level: Float, u: Float, outgoing: Boolean): Float {
    val g = level.toDouble().coerceIn(1e-4, 1.0)
    val w = 2.0 * (if (outgoing) acos(g) else asin(g)) / PI
    val k = when {
        w <= 0.0 -> 4.0
        w >= 1.0 -> 0.25
        else -> (ln(w) / ln(u.toDouble().coerceIn(0.05, 0.95))).coerceIn(0.25, 4.0)
    }
    return ((1.0 + log2(k) / 2.0) / 2.0).toFloat().coerceIn(0f, 1f)
}

/** The two panels and the four lines, in pixels: the drawing and the grips read the same numbers. */
private fun waveGeometry(
    w: Float,
    h: Float,
    dp: (Float) -> Float,
    left: Float,
    right: Float,
    edit: MixEdit,
): WaveGeom {
    val edge = dp(10f)
    val gap = dp(14f)
    val each = ((h - edge * 2 - gap) / 2f).coerceAtLeast(48f)
    val a = PanelGeom(edge, edge + each)
    val b = PanelGeom(edge + each + gap, edge + each * 2 + gap)
    val l = w * left
    val r = w * right
    val span = (r - l).coerceAtLeast(1f)
    fun x(t: Float) = l + span * t.coerceIn(0f, 1f)
    fun music(line: app.myspoti.automix.MixCurve.Line, panel: PanelGeom, outgoing: Boolean): LineGeom {
        val mid = (line.start + line.end) / 2f
        return LineGeom(
            start = Offset(x(line.start), panel.y(if (outgoing) 1f else 0f)),
            mid = Offset(x(mid), panel.y(levelAt(mid, line, outgoing))),
            end = Offset(x(line.end), panel.y(if (outgoing) 0f else 1f)),
        )
    }
    fun voices(line: app.myspoti.automix.MixCurve.Line, panel: PanelGeom): LineGeom {
        val mid = (line.start + line.end) / 2f
        return LineGeom(
            start = Offset(x(line.start), panel.floor),
            mid = Offset(x(mid), panel.voiceY(app.myspoti.automix.MixCurve.voiceDepth(mid.toDouble(), line).toFloat())),
            end = Offset(x(line.end), panel.floor),
        )
    }
    return WaveGeom(
        l = l,
        r = r,
        a = a,
        b = b,
        musicA = music(edit.musicA, a, outgoing = true),
        musicB = music(edit.musicB, b, outgoing = false),
        vocalA = voices(edit.vocalA, a),
        vocalB = voices(edit.vocalB, b),
    )
}

private fun dist(x0: Float, y0: Float, x1: Float, y1: Float): Float {
    val dx = x0 - x1
    val dy = y0 - y1
    return kotlin.math.sqrt(dx * dx + dy * dy)
}

/** A box that knows its own width, without the experimental-API opt-in of BoxWithConstraints. */
@Composable
private fun BoxWithConstraintsCompat(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxWithConstraintsScope.() -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, content = content)
}

/**
 * The engine's own last words, folded away behind one line: what the player did with the plan, and
 * — when a pair fell back on the faders — which condition held the arm back. The page is where the
 * transition is judged, so the reason it did not play is here rather than three screens away.
 */
@Composable
private fun EngineJournal() {
    val lines = com.music.spotui.automix.AutoMix.journalSnapshot
    if (lines.isEmpty()) return
    // Open: while a drawing is being made sense of, the engine's own words are the most useful
    // thing on the page, and a screenshot of them is the whole report.
    var open by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.transition_journal_title) + (if (open) " ▾" else " ▸"),
                color = Color(0xFF7A7A7A),
                fontSize = 10.sp,
            )
        }
        if (open) {
            for (line in lines.takeLast(8)) {
                Text(
                    line,
                    color = Color(0xFF9A9A9A),
                    fontSize = 9.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                )
            }
        }
    }
}

/** Which of the two ways this pair will be heard, as the engine itself answers it. */
private data class EngineNote(
    val kind: Kind,
    val sec: Double = 0.0,
    val loops: Int = 0,
    val cuts: Int = 0,
    val why: String = "",
) {
    enum class Kind { WAIT, OFF, DECK, FADERS, INVALID }
}

/**
 * One line under the panels: the plan engine's own answer for this pair — a data plan (the lines,
 * the repeats and the voices' cut all play in the audio chain), or the player's faders (the lines
 * only), or the pair refused and why. Small and grey: it is a read-out, not a control.
 */
@Composable
private fun EngineLine(note: EngineNote?) {
    if (note == null) {
        Text(
            stringResource(R.string.transition_engine_waiting),
            color = Color(0xFF8A8A8A),
            fontSize = 10.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp),
        )
        return
    }
    if (note.kind == EngineNote.Kind.WAIT) return
    val text = when (note.kind) {
        EngineNote.Kind.WAIT -> return
        EngineNote.Kind.OFF -> stringResource(R.string.transition_engine_off)
        EngineNote.Kind.DECK -> stringResource(R.string.transition_engine_deck, note.sec, note.loops, note.cuts)
        EngineNote.Kind.FADERS -> stringResource(R.string.transition_engine_faders)
        EngineNote.Kind.INVALID -> stringResource(R.string.transition_engine_invalid, note.why)
    }
    Text(
        text,
        color = when (note.kind) {
            EngineNote.Kind.DECK -> Color(0xFF9BD39B)
            EngineNote.Kind.INVALID, EngineNote.Kind.OFF -> Color(0xFFF0C24A)
            else -> Color(0xFF8A8A8A)
        },
        fontSize = 10.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp),
    )
}

/**
 * What the two points will do, in words — the plan the page will ask for, and why the player may
 * not mix this pair at all (the app only mixes audio it has: a stream still on Spotify, a phone
 * saving data on a mobile network, a song its analyser has not reached…).
 */
@Composable
private fun MixStatusLine(edit: MixEdit, bpmA: Int?, a: SongsModel, b: SongsModel?) {
    val why = com.music.spotui.automix.AutoMix.whyNot()
    val bars = edit.bars
    // Four beats a bar, as AutoMix asks the planner for the window.
    val lengthSec = app.myspoti.automix.MixWindow.windowSec(bars, bpmA?.toDouble())
    val durA = a.durationMs / 1000.0
    val durB = (b?.durationMs ?: 0) / 1000.0
    val endA = (durA * edit.aOut)
    val startMix = (endA - lengthSec).coerceAtLeast(durA * edit.aIn).coerceAtLeast(0.0)
    val startB = (durB * edit.bIn).coerceAtLeast(0.0)
    val planText = if (durA > 0) {
        stringResource(
            R.string.transition_plan_line, bars, clockLabel(startMix), clockLabel(endA),
            if (durB > 0) clockLabel(startB) else "--:--",
        )
    } else null
    // Whether the app itself holds each song's audio: a download, a file of the phone, an extension.
    // The player's own source at this moment says nothing about the pair (it may be Spotify simply
    // because nothing of this list has been played yet).
    val held = remember(a.url, b?.url, why) {
        fun has(s: SongsModel?) = s != null && (
            s.url.startsWith("file:") || s.url.startsWith("content:") ||
                com.music.spotui.data.offline.OfflineStore.isDownloaded(s.spotifyTrackId) ||
                com.music.spotui.extensions.Extensions.hasAudioSource()
            )
        has(a) && (b == null || has(b))
    }
    // An advice, not a refusal: the two songs are the app's own, the mix only needs it to play them.
    val advice = why == com.music.spotui.automix.AutoMix.Reason.SpotifyStream && held
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        if (planText != null) Text(planText, color = Color(0xFFBFBFBF), fontSize = 11.sp)
        val whyText = when (why) {
            null -> null
            com.music.spotui.automix.AutoMix.Reason.Off -> stringResource(R.string.transition_why_off)
            com.music.spotui.automix.AutoMix.Reason.SpotifyStream ->
                stringResource(if (held) R.string.transition_why_local_ready else R.string.transition_why_spotify)
            com.music.spotui.automix.AutoMix.Reason.Cast -> stringResource(R.string.transition_why_cast)
            com.music.spotui.automix.AutoMix.Reason.Album -> stringResource(R.string.transition_why_album)
            com.music.spotui.automix.AutoMix.Reason.Podcast -> stringResource(R.string.transition_why_podcast)
            com.music.spotui.automix.AutoMix.Reason.MobileData -> stringResource(R.string.transition_why_mobile)
            com.music.spotui.automix.AutoMix.Reason.Frugal -> stringResource(R.string.transition_why_frugal)
            com.music.spotui.automix.AutoMix.Reason.NotAnalyzed -> stringResource(R.string.transition_why_unanalysed)
        }
        if (whyText != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                whyText,
                color = if (advice) Color(0xFFBFBFBF) else Color(0xFFF0C24A),
                fontSize = 11.sp,
            )
        }
    }
}

/** AutoMix off: the page's one blocking switch, with the tap that turns it on. */
@Composable
private fun AutoMixOffCard(onEnable: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF241C0E))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.transition_automix_off_title),
                color = Color(0xFFF0C24A), fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
            Text(
                stringResource(R.string.transition_automix_off_body),
                color = Color(0xFFBFBFBF), fontSize = 11.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.transition_automix_off_action),
            color = Color(0xFF0E0E0E), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(SaveGreen)
                .clickable { onEnable() }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** The length chip: the window in bars, with its menu. */
@Composable
private fun BarsChip(bars: Int, onPick: (Int) -> Unit) {
    // Open: while a drawing is being made sense of, the engine's own words are the most useful
    // thing on the page, and a screenshot of them is the whole report.
    var open by remember { mutableStateOf(true) }
    Box {
        Text(
            text = stringResource(R.string.transition_bars, bars) + "  ▾",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF2A2A2A))
                .clickable { open = true }
                .padding(horizontal = 14.dp, vertical = 7.dp),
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

/** Custom · Auto · Fade · Rise, as the page's own bar: the chosen one white, the rest dark. */
@Composable
private fun PresetBar(current: MixEdit.Preset, onPick: (MixEdit.Preset) -> Unit) {
    val entries = listOf(
        MixEdit.Preset.CUSTOM to stringResource(R.string.transition_preset_custom),
        MixEdit.Preset.AUTO to "✦ " + stringResource(R.string.transition_preset_auto),
        MixEdit.Preset.FADE to stringResource(R.string.transition_preset_fade),
        MixEdit.Preset.RISE to stringResource(R.string.transition_preset_rise),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entries.forEach { (preset, label) ->
            val selected = preset == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Color.White else Card)
                    .clickable { onPick(preset) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) Color.Black else Color(0xFFEDEDED),
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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

/** The shortest part of a song the two grips may leave between them. */
private const val MIN_PART = 0.04f

/** The room each end of the range track keeps, so a grip is never cut by the page's edge. */
private val GRIP_PAD = 9.dp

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


private fun pct(f: Float): String = (f * 100f).roundToInt().toString()

/** Seconds since the start of a song, as m:ss. */
private fun clockLabel(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toInt()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** Where a share of a song falls, as m:ss. */
private fun timeLabel(durationMs: Int, frac: Float): String {
    if (durationMs <= 0) return "--:--"
    val total = (durationMs * frac.coerceIn(0f, 1f)).toInt() / 1000
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

private fun durationLabel(ms: Int): String {
    if (ms <= 0) return ""
    val total = ms / 1000
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

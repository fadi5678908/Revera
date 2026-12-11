package com.music.spotui.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A listener's own transition out of one song: which preset plays and how long it lasts. It is
 * kept per list (a playlist, an album, the queue) so the same song can mix differently in two
 * playlists; an entry kept under an empty list is the fallback wherever else the song plays.
 *
 * The editor behind it is `TransitionEditorScreen`; [com.music.spotui.automix.AutoMix] reads it
 * when it plans the transition, and only the parts the plan engine can honour are applied: the
 * length in bars, the preset's sound, and for [Preset.CUSTOM] the shape of the crossfader.
 */
data class MixEdit(
    val preset: Preset = Preset.AUTO,
    /** The window's length in bars of the outgoing song. */
    val bars: Int = 8,
    /**
     * The first song's music line: where its hand-over starts and ends in the window, and its bend
     * (0.5 is equal power, below lets go early, above holds on longer).
     */
    val musicA: app.myspoti.automix.MixCurve.Line = app.myspoti.automix.MixCurve.Line(),
    /** The second song's music line, its own start, end and bend. */
    val musicB: app.myspoti.automix.MixCurve.Line = app.myspoti.automix.MixCurve.Line(),
    /** The first song's voices line: its span, and how far the middle of the image is cut (0 … 1). */
    val vocalA: app.myspoti.automix.MixCurve.Line = app.myspoti.automix.MixCurve.Line(shape = 0f),
    /** The second song's voices line. */
    val vocalB: app.myspoti.automix.MixCurve.Line = app.myspoti.automix.MixCurve.Line(shape = 0f),
    /** Where the outgoing song's part begins and ends, as shares of its length (0 … 1). */
    val aIn: Float = 0f,
    val aOut: Float = 1f,
    /** Where the incoming song's part begins and ends, as shares of its length. */
    val bIn: Float = 0f,
    val bOut: Float = 1f,
    /**
     * The listener's own repeat: on, the stretch of the window it holds (two points, [loopFrom] and
     * [loopTo], as shares of it) and how many passes it makes before the songs carry on.
     */
    val loopOn: Boolean = false,
    val loopFrom: Float = 0.25f,
    val loopTo: Float = 0.5f,
    val loopCount: Int = 2,
    val savedAtMs: Long = 0L,
) {
    /** Whether the listener moved either song's start or end off the whole song. */
    val windowSet: Boolean get() = app.myspoti.automix.MixWindow.custom(aIn, aOut, bIn, bOut)

    /** Nothing of the listener's own: the entry is dropped and the planner decides alone. */
    val isDefault: Boolean
        get() = preset == Preset.AUTO && musicA == NEUTRAL_MUSIC && musicB == NEUTRAL_MUSIC &&
            vocalA == NEUTRAL_VOICES && vocalB == NEUTRAL_VOICES && bars == 8 && !windowSet && !loopOn

    /**
     * The presets of the editor, as the official transition page lists them. [AUTO] is no setting
     * of its own: the planner decides for the pair.
     */
    enum class Preset(val wire: String) {
        AUTO("auto"),
        CUSTOM("custom"),
        FADE("fade"),
        RISE("rise"),
        CUT("cut"),
        ECHO("echo"),
        LOOP("loop");

        companion object {
            fun of(wire: String): Preset = entries.firstOrNull { it.wire == wire } ?: AUTO
        }
    }

    /** The repeats the editor offers, in passes of the stretch the listener picked. */
    companion object {
        val BARS = listOf(2, 4, 8, 16)
        val LOOPS = listOf(2, 3, 4, 6, 8)
        /** A line across the whole window: no setting of the listener's own. */
        val NEUTRAL_MUSIC = app.myspoti.automix.MixCurve.Line()
        val NEUTRAL_VOICES = app.myspoti.automix.MixCurve.Line(shape = 0f)
    }
}

/** The saved [MixEdit]s, on this phone only, as `ListenHistory` keeps its listens. */
object MixEdits {
    /** The key of an entry kept for every list (the editor's "wherever this song plays"). */
    private const val ANY = "*"
    private const val FILE_NAME = "mix-edits.json"

    private var file: File? = null
    private val lock = Any()
    private var loaded: MutableMap<String, MixEdit>? = null

    fun init(context: Context) = synchronized(lock) {
        file = File(context.filesDir, FILE_NAME)
        loaded = null
    }

    /**
     * A song's key, however its address is written. The editor has a song's Spotify uri; the player
     * has the address it plays (`myspoti://track/<id>` for a stream, a file for a download), so both
     * are read as the song's own id — otherwise an edit saved on the page was never found again.
     */
    private fun trackKey(trackUri: String): String {
        val s = trackUri.trim()
        return when {
            s.startsWith("spotify:track:") -> s.removePrefix("spotify:track:").substringBefore('?')
            s.startsWith("myspoti://track/") -> s.removePrefix("myspoti://track/").substringBefore('?')
            s.startsWith("myspoti:") && s.contains("/track/") -> s.substringAfter("/track/").substringBefore('?')
            else -> s
        }
    }

    private fun key(contextUri: String, trackUri: String) =
        contextUri.ifBlank { ANY } + "\u0000" + trackKey(trackUri)

    /**
     * An edit being heard before it is saved (the editor's Preview): the planner asks for it from
     * now on, and the entry on disk is left as the listener last saved it. Null clears it.
     */
    @Volatile private var draft: Pair<Pair<String, String>, MixEdit>? = null

    fun hear(contextUri: String, trackUri: String, edit: MixEdit?) {
        draft = edit?.let { (contextUri to trackKey(trackUri)) to it }
    }

    private fun heard(contextUri: String, trackUri: String): MixEdit? {
        val d = draft ?: return null
        if (trackKey(trackUri) != d.first.second) return null
        if (contextUri.ifBlank { ANY } != d.first.first.ifBlank { ANY }) return null
        return d.second
    }

    private fun read(): MutableMap<String, MixEdit> = synchronized(lock) {
        loaded?.let { return it }
        val map = HashMap<String, MixEdit>()
        val f = file
        if (f != null && f.isFile) runCatching {
            val o = JSONObject(f.readText())
            o.keys().forEach { k ->
                val e = o.optJSONObject(k) ?: return@forEach
                map[k] = MixEdit(
                    preset = MixEdit.Preset.of(e.optString("preset")),
                    bars = e.optInt("bars", 8).coerceIn(1, 32),
                    // An entry kept before the songs had a line each carries one number: that bend
                    // (or that depth) across the whole window.
                    musicA = line(e, "musicA", "curveA", "curve", MixEdit.NEUTRAL_MUSIC),
                    musicB = line(e, "musicB", "curveB", "curve", MixEdit.NEUTRAL_MUSIC),
                    vocalA = line(e, "vocalA", "vocalA", "vocalDuck", MixEdit.NEUTRAL_VOICES),
                    vocalB = line(e, "vocalB", "vocalB", "vocalDuck", MixEdit.NEUTRAL_VOICES),
                    aIn = e.optDouble("aIn", 0.0).toFloat().coerceIn(0f, 1f),
                    aOut = e.optDouble("aOut", 1.0).toFloat().coerceIn(0f, 1f),
                    bIn = e.optDouble("bIn", 0.0).toFloat().coerceIn(0f, 1f),
                    bOut = e.optDouble("bOut", 1.0).toFloat().coerceIn(0f, 1f),
                    loopOn = e.optBoolean("loopOn", false),
                    loopFrom = e.optDouble("loopFrom", 0.25).toFloat().coerceIn(0f, 0.94f),
                    loopTo = e.optDouble("loopTo", 0.5).toFloat().coerceIn(0.06f, 1f),
                    loopCount = e.optInt("loopCount", 2).coerceIn(0, 16),
                    savedAtMs = e.optLong("at"),
                )
            }
        }
        loaded = map
        map
    }

    /** The edit that governs [trackUri] in [contextUri]: its own list's, else the one kept for every list. */
    fun get(contextUri: String, trackUri: String): MixEdit? {
        if (trackUri.isBlank()) return null
        heard(contextUri, trackUri)?.let { return it }
        return synchronized(lock) {
            val map = read()
            map[key(contextUri, trackUri)] ?: map[key("", trackUri)]
        }
    }

    fun set(contextUri: String, trackUri: String, edit: MixEdit) = synchronized(lock) {
        if (trackUri.isBlank()) return@synchronized
        val map = read()
        val k = key(contextUri, trackUri)
        // Auto at the page's default window is not a setting: the entry goes away, and the
        // planner is left wholly to itself for this song (that is how an edit is undone).
        if (edit.isDefault) map.remove(k)
        else map[k] = edit.copy(savedAtMs = System.currentTimeMillis())
        write(map)
    }

    fun remove(contextUri: String, trackUri: String) = synchronized(lock) {
        val map = read()
        map.remove(key(contextUri, trackUri))
        write(map)
    }

    /** How many songs have an edit of their own (the settings page's count). */
    fun count(): Int = synchronized(lock) { read().size }

    /** One line as it is kept: its span and its shape. */
    private fun lineJson(l: app.myspoti.automix.MixCurve.Line) = JSONObject()
        .put("from", l.from.toDouble()).put("to", l.to.toDouble()).put("shape", l.shape.toDouble())
        // The points the listener put on the line itself, in order.
        .put(
            "points",
            JSONArray().apply {
                l.points.forEach { p ->
                    put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
                }
            },
        )

    /** A line read back, or the single number an older entry kept under [legacy] (or [older]). */
    private fun line(
        o: JSONObject,
        key: String,
        legacy: String,
        older: String,
        fallback: app.myspoti.automix.MixCurve.Line,
    ): app.myspoti.automix.MixCurve.Line {
        o.optJSONObject(key)?.let { j ->
            val points = j.optJSONArray("points")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { p ->
                        app.myspoti.automix.MixCurve.Point(
                            x = p.optDouble("x", 0.0).toFloat().coerceIn(0f, 1f),
                            y = p.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                        )
                    }
                }
            }.orEmpty()
            return app.myspoti.automix.MixCurve.Line(
                from = j.optDouble("from", 0.0).toFloat().coerceIn(0f, 1f),
                to = j.optDouble("to", 1.0).toFloat().coerceIn(0f, 1f),
                shape = j.optDouble("shape", fallback.shape.toDouble()).toFloat().coerceIn(0f, 1f),
                points = points,
            )
        }
        val n = if (o.has(legacy)) o.optDouble(legacy).takeIf { !it.isNaN() }
        else if (o.has(older)) o.optDouble(older).takeIf { !it.isNaN() } else null
        return if (n != null) app.myspoti.automix.MixCurve.Line(shape = n.toFloat().coerceIn(0f, 1f)) else fallback
    }

    private fun write(map: Map<String, MixEdit>) = synchronized(lock) {
        val f = file ?: return@synchronized
        runCatching {
            val o = JSONObject()
            map.forEach { (k, e) ->
                o.put(k, JSONObject().put("preset", e.preset.wire).put("bars", e.bars)
                    .put("musicA", lineJson(e.musicA)).put("musicB", lineJson(e.musicB))
                    .put("vocalA", lineJson(e.vocalA)).put("vocalB", lineJson(e.vocalB))
                    .put("aIn", e.aIn.toDouble()).put("aOut", e.aOut.toDouble())
                    .put("bIn", e.bIn.toDouble()).put("bOut", e.bOut.toDouble())
                    .put("loopOn", e.loopOn).put("loopFrom", e.loopFrom.toDouble())
                    .put("loopTo", e.loopTo.toDouble()).put("loopCount", e.loopCount)
                    .put("at", e.savedAtMs))
            }
            f.writeText(o.toString())
        }
        Unit
    }

    /** Forgets every edit (sign-out: they belong to the account's lists). */
    fun clear() = synchronized(lock) {
        loaded = null
        file?.let { runCatching { it.delete() } }
    }
}

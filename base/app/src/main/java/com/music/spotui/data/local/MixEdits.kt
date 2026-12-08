package com.music.spotui.data.local

import android.content.Context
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
    /** The custom crossfader (the music's line): 0 hands over early, 1 holds the outgoing song longer, 0.5 is equal power. */
    val curve: Float = 0.5f,
    /** The vocals' line: how far the band the voices sit in drops at the middle of the window, 0 … 1. */
    val vocalDuck: Float = 0f,
    /** Where the outgoing song's part begins and ends, as shares of its length (0 … 1). */
    val aIn: Float = 0f,
    val aOut: Float = 1f,
    /** Where the incoming song's part begins and ends, as shares of its length. */
    val bIn: Float = 0f,
    val bOut: Float = 1f,
    val savedAtMs: Long = 0L,
) {
    /** Whether the listener moved either song's start or end off the whole song. */
    val windowSet: Boolean get() = app.myspoti.automix.MixWindow.custom(aIn, aOut, bIn, bOut)

    /** Nothing of the listener's own: the entry is dropped and the planner decides alone. */
    val isDefault: Boolean
        get() = preset == Preset.AUTO && curve == 0.5f && vocalDuck == 0f && bars == 8 && !windowSet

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

    /** The lengths the editor offers, in bars. */
    companion object {
        val BARS = listOf(2, 4, 8, 16)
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

    private fun key(contextUri: String, trackUri: String) = contextUri.ifBlank { ANY } + "\u0000" + trackUri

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
                    curve = e.optDouble("curve", 0.5).toFloat().coerceIn(0f, 1f),
                    vocalDuck = e.optDouble("vocalDuck", 0.0).toFloat().coerceIn(0f, 1f),
                    aIn = e.optDouble("aIn", 0.0).toFloat().coerceIn(0f, 1f),
                    aOut = e.optDouble("aOut", 1.0).toFloat().coerceIn(0f, 1f),
                    bIn = e.optDouble("bIn", 0.0).toFloat().coerceIn(0f, 1f),
                    bOut = e.optDouble("bOut", 1.0).toFloat().coerceIn(0f, 1f),
                    savedAtMs = e.optLong("at"),
                )
            }
        }
        loaded = map
        map
    }

    /** The edit that governs [trackUri] in [contextUri]: its own list's, else the one kept for every list. */
    fun get(contextUri: String, trackUri: String): MixEdit? = synchronized(lock) {
        if (trackUri.isBlank()) return null
        val map = read()
        map[key(contextUri, trackUri)] ?: map[key("", trackUri)]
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

    private fun write(map: Map<String, MixEdit>) = synchronized(lock) {
        val f = file ?: return@synchronized
        runCatching {
            val o = JSONObject()
            map.forEach { (k, e) ->
                o.put(k, JSONObject().put("preset", e.preset.wire).put("bars", e.bars)
                    .put("curve", e.curve.toDouble()).put("vocalDuck", e.vocalDuck.toDouble())
                    .put("aIn", e.aIn.toDouble()).put("aOut", e.aOut.toDouble())
                    .put("bIn", e.bIn.toDouble()).put("bOut", e.bOut.toDouble())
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
